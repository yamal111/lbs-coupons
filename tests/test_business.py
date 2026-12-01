"""Real HTTP/PostGIS integration tests. Run with TEST_URL, TEST_DSN and TEST_ADMIN_PASSWORD."""

import hashlib
import os
import secrets
import threading
import time
import unittest
import uuid
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timedelta, timezone

import psycopg
import requests


def simultaneous(tasks):
    barrier = threading.Barrier(len(tasks), timeout=60)

    def start(task):
        barrier.wait()
        return task()

    with ThreadPoolExecutor(max_workers=len(tasks)) as pool:
        return list(pool.map(start, tasks))


def api(method, path, token=None, body=None):
    cookies = {"nearby_session": token} if token else {}
    return requests.request(method, Business.base + path, cookies=cookies, json=body,
                            headers={"X-App-Request": "1"}, timeout=(15, 90))


def ok(response):
    if response.status_code != 200:
        raise AssertionError(f"{response.request.method} {response.url}: {response.status_code} {response.text}")
    return response.json()


def pages(url, token=None):
    rows = []
    while True:
        batch = ok(api("GET", url + f"&offset={len(rows)}&limit=100", token))
        rows.extend(batch)
        if len(batch) < 100:
            return rows


class Business(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.dsn = os.environ["TEST_DSN"]
        cls.base = os.environ["TEST_URL"].rstrip("/")
        if not cls.base.endswith("/api"):
            cls.base += "/api"
        cls.db = psycopg.connect(cls.dsn, autocommit=True)
        cls.addClassCleanup(cls.db.close)
        if cls.db.execute("SELECT current_database()").fetchone()[0] != "coupons_test":
            raise RuntimeError("Integration tests require a dedicated database named coupons_test")
        login = api("POST", "/login", body={"username": "admin", "password": os.environ["TEST_ADMIN_PASSWORD"]})
        ok(login)
        cls.admin = login.cookies["nearby_session"]
        digest = hashlib.sha256(cls.admin.encode()).hexdigest()
        if not cls.db.execute("SELECT 1 FROM app_session WHERE token_hash=%s", (digest,)).fetchone():
            raise RuntimeError("TEST_URL and TEST_DSN must point to the same coupons_test database")
        cls.prefix = "it_" + uuid.uuid4().hex[:12]
        # Seed 100 distinct consumers directly in the isolated DB. Each HTTP request still
        # authenticates its cookie through the production session filter.
        cls.users = []
        with cls.db.transaction():
            for i in range(100):
                user = cls.db.execute("""
                    INSERT INTO app_user(username,password_hash,role) VALUES (%s,'unused','USER') RETURNING id
                    """, (f"{cls.prefix}_{i}",)).fetchone()[0]
                token = secrets.token_urlsafe(32)
                cls.db.execute("""
                    INSERT INTO app_session(token_hash,user_id,expires_at)
                    VALUES (%s,%s,clock_timestamp()+interval '1 hour')
                    """, (hashlib.sha256(token.encode()).hexdigest(), user))
                cls.users.append(token)

    def create(self, **changes):
        now = datetime.now(timezone.utc)
        body = {"name": self.prefix + "_活动", "kind": "AMOUNT", "value": 500, "thresholdCents": 0,
                "storeScope": "ALL", "productScope": "ALL", "storeIds": [], "productIds": [],
                "claimStart": (now - timedelta(days=1)).isoformat(), "claimEnd": (now + timedelta(days=1)).isoformat(),
                "validDays": 3, "totalStock": 10, "online": True}
        body.update(changes)
        return ok(api("POST", "/admin/campaigns", self.admin, body))

    def claim(self, campaign, user=0):
        return api("POST", f"/campaigns/{campaign['id']}/claim", self.users[user], {})

    def invariant(self, campaign):
        total, remain, issued = self.db.execute("""
            SELECT c.total_stock,c.remain_stock,(SELECT count(*) FROM voucher v WHERE v.campaign_id=c.id)
            FROM campaign c WHERE c.id=%s
            """, (campaign["id"],)).fetchone()
        self.assertGreaterEqual(remain, 0)
        self.assertEqual(total, remain + issued)
        return total, remain, issued

    def test_100_users_compete_for_10(self):
        c = self.create(totalStock=10)
        results = simultaneous([lambda i=i: self.claim(c, i) for i in range(100)])
        self.assertCountEqual([r.status_code for r in results], [200] * 10 + [409] * 90)
        self.assertEqual(len({r.json()["voucherId"] for r in results if r.ok}), 10)
        self.assertEqual(self.invariant(c), (10, 0, 10))

    def test_50_retries_by_one_user(self):
        c = self.create(totalStock=1)
        results = simultaneous([lambda: self.claim(c)] * 50)
        self.assertEqual(len({ok(r)["voucherId"] for r in results}), 1)
        self.assertEqual(self.invariant(c), (1, 0, 1))
        url = "/nearby?lon=121.4737&lat=31.2304"
        claimed = next(row for row in pages(url, self.users[0]) if row["id"] == c["id"])
        self.assertEqual(claimed["claimStatus"], "CLAIMED")
        # A sold-out campaign this caller does not hold is no longer claimable, so it drops out
        # of the nearby list instead of showing a dead 已领完 button; the holder still sees it.
        self.assertEqual([row["id"] for row in pages(url, self.users[1]) if row["id"] == c["id"]], [])

    def test_claim_waiting_past_deadline(self):
        c = self.create()
        with ThreadPoolExecutor(max_workers=1) as pool, psycopg.connect(self.dsn) as locker:
            # Publish the deadline first, then block the API's campaign lock before it expires.
            deadline = self.db.execute("""
                UPDATE campaign SET claim_end=clock_timestamp()+interval '3 seconds' WHERE id=%s RETURNING claim_end
                """, (c["id"],)).fetchone()[0]
            locker.execute("SELECT id FROM campaign WHERE id=%s FOR UPDATE", (c["id"],))
            future = pool.submit(self.claim, c)
            while True:
                waiting, before_end = self.db.execute("""
                    SELECT EXISTS(SELECT 1 FROM pg_stat_activity WHERE datname=current_database()
                        AND wait_event_type='Lock' AND query ILIKE 'SELECT * FROM campaign WHERE id=%FOR UPDATE%'),
                        clock_timestamp()<%s
                    """.replace("id=%FOR UPDATE%", "id=%%FOR UPDATE%%"), (deadline,)).fetchone()
                self.assertTrue(before_end, "The HTTP transaction did not demonstrably wait before the cutoff")
                if waiting:
                    break
                time.sleep(0.025)
            locker.execute("SELECT pg_sleep(greatest(0,extract(epoch FROM %s::timestamptz-clock_timestamp()))+0.1)",
                           (deadline,))
            locker.commit()
            self.assertEqual(future.result().status_code, 409)
        self.assertEqual(self.invariant(c), (10, 10, 0))

    def test_stock_down_and_claim_races(self):
        c = self.create(totalStock=7)
        first = ok(self.claim(c))["voucherId"]
        path = f"/admin/campaigns/{c['id']}"
        adjustment = {"delta": 5, "requestId": str(uuid.uuid4())}
        tasks = [lambda i=i: self.claim(c, i) for i in range(1, 31)]
        tasks += [lambda: api("POST", path + "/stock", self.admin, adjustment)] * 6
        tasks += [lambda: api("POST", path + "/online", self.admin, {"online": False})]
        answers = simultaneous(tasks)
        self.assertTrue(all(r.status_code in (200, 409) for r in answers[:30]))
        for answer in answers[30:]:
            ok(answer)
        self.assertEqual(len({r.json()["remainStock"] for r in answers[30:36]}), 1)
        total, remain, issued = self.invariant(c)
        self.assertEqual(total, 12)
        self.assertEqual(issued, 1 + sum(r.ok for r in answers[:30]))
        self.assertEqual(ok(self.claim(c))["voucherId"], first)
        self.assertEqual(self.claim(c, 99).status_code, 409)
        self.assertEqual(api("POST", path + "/stock", self.admin, {**adjustment, "delta": 1}).status_code, 409)
        self.assertEqual(api("POST", path + "/stock", self.admin,
                             {"delta": -(remain + 1), "requestId": str(uuid.uuid4())}).status_code, 409)
        if remain:
            shrink = {"delta": -remain, "requestId": str(uuid.uuid4())}
            for _ in range(2):
                self.assertEqual(ok(api("POST", path + "/stock", self.admin, shrink))["remainStock"], 0)
        self.assertEqual(self.invariant(c), (issued, 0, issued))

    def test_postgis_boundary_and_nearest_open_store(self):
        catalog = ok(api("GET", "/catalog"))
        active = [s for s in catalog["stores"] if s["active"]]
        stores = {s["id"]: s for s in active}
        self.assertFalse(next(s for s in catalog["stores"] if s["id"] == 5)["active"])
        center_only = self.create(storeScope="SPECIFIED", storeIds=[1, 5])
        closed_only = self.create(storeScope="SPECIFIED", storeIds=[5])
        multiple = self.create(storeScope="SPECIFIED", storeIds=[1, 2])
        all_stores = self.create()
        offline = self.create(online=False)

        def near(point):
            rows = pages(f"/nearby?lon={point['lon']}&lat={point['lat']}")
            self.assertEqual(len(rows), len({r["id"] for r in rows}))
            self.assertEqual([r["distanceMeters"] for r in rows], sorted(r["distanceMeters"] for r in rows))
            return {r["id"]: r for r in rows}

        for meters in (4999, 5000, 5001):
            point = next(p for p in catalog["points"] if f"{meters:,}" in p["name"])
            rows = near(point)
            self.assertEqual(center_only["id"] in rows, meters <= 5000)
            if meters <= 5000:
                self.assertAlmostEqual(rows[center_only["id"]]["distanceMeters"], meters, places=3)
        rows = near(stores[2])
        self.assertNotIn(closed_only["id"], rows)
        self.assertNotIn(offline["id"], rows)
        self.assertEqual(rows[multiple["id"]]["storeId"], 2)
        self.assertEqual(rows[all_stores["id"]]["storeId"], 2)
        self.assertEqual(api("GET", "/nearby?lon=181&lat=0").status_code, 400)

    def test_checkout_snapshot_scope_and_idempotency(self):
        c = self.create(kind="PERCENT", value=85, storeScope="SPECIFIED", storeIds=[4],
                        productScope="SPECIFIED", productIds=[1], thresholdCents=3000)
        user = self.users[0]
        voucher = ok(self.claim(c))["voucherId"]
        updated = {**c, "value": 50, "storeIds": [1]}
        ok(api("POST", f"/admin/campaigns/{c['id']}", self.admin, updated))
        self.assertEqual(api("POST", f"/admin/campaigns/{c['id']}", self.admin, updated).status_code,409)
        order = dict(voucherId=voucher, storeId=4, orderKey=str(uuid.uuid4()),
                     items=[dict(productId=1,quantity=1),dict(productId=3,quantity=1)])
        expected = dict(subtotalCents=5000, eligibleCents=3200, discountCents=480, payableCents=4520)
        order["expectedQuote"] = expected
        far = next(s for s in ok(api("GET","/catalog"))["stores"] if s["id"]==4)
        rows = pages(f"/nearby?lon={far['lon']}&lat={far['lat']}",user)
        owned = next(row for row in rows if row["id"] == c["id"])
        self.assertEqual((owned["value"],owned["storeId"],owned["storeIds"]), (85,4,[4]))
        for _ in range(2):
            self.assertEqual(ok(api("POST","/quote",user,order)),expected)
        for invalid in [{**order,"storeId":1},{**order,"items":[dict(productId=3,quantity=4)]}]:
            self.assertEqual(api("POST","/redeem",user,invalid).status_code,400)
        self.assertEqual(api("POST","/redeem",self.users[1],order).status_code,404)
        other = {**order,"orderKey":str(uuid.uuid4())}
        results = simultaneous([lambda cart=cart: api("POST","/redeem",user,cart) for cart in (order,other)])
        self.assertCountEqual([r.status_code for r in results],[200,409])
        winning = [order,other][next(i for i,r in enumerate(results) if r.ok)]
        for response in simultaneous([lambda: api("POST","/redeem",user,winning)] * 10):
            self.assertEqual(ok(response),expected)
        wallet = ok(api("GET","/wallet",user))
        self.assertEqual(next(v["useStatus"] for v in wallet if v["voucherId"]==voucher),"USED")

    def test_expired_voucher_denied(self):
        c = self.create()
        vid = ok(self.claim(c))["voucherId"]
        self.db.execute("UPDATE voucher SET valid_from=now()-interval '2 days', valid_until=now()-interval '1 day' WHERE id=%s",(vid,))
        order = dict(voucherId=vid,storeId=1,orderKey=str(uuid.uuid4()),items=[dict(productId=1,quantity=1)])
        self.assertEqual(api("POST","/redeem",self.users[0],order).status_code,409)

    def test_price_change_requires_new_confirmation(self):
        product = ok(api("POST","/admin/products",self.admin,dict(name=self.prefix,priceCents=2000,active=True)))
        c = self.create()
        user = self.users[1]
        order = dict(voucherId=ok(self.claim(c,1))["voucherId"],storeId=1,orderKey=str(uuid.uuid4()),
                     items=[dict(productId=product["id"],quantity=1)])
        order["expectedQuote"] = ok(api("POST","/quote",user,order))
        ok(api("POST","/admin/products",self.admin,{**product,"priceCents":2500}))
        self.assertEqual(api("POST","/redeem",user,order).status_code,409)
        order["expectedQuote"] = ok(api("POST","/quote",user,order))
        self.assertEqual(ok(api("POST","/redeem",user,order))["payableCents"],2000)

    def test_fixed_validity_covers_issuance_window(self):
        c = self.create()
        invalid = {**c,"validDays":None,"validFrom":c["claimStart"],
                   "validUntil":datetime.now(timezone.utc).isoformat()}
        self.assertEqual(api("POST",f"/admin/campaigns/{c['id']}",self.admin,invalid).status_code,400)

    def test_nearby_page_is_sorted_after_store_deduplication(self):
        url = "/nearby?lon=121.4737&lat=31.2304&kind=AMOUNT"
        first = ok(api("GET",url+"&limit=1"))
        second = ok(api("GET",url+"&limit=1&offset=1"))
        self.assertEqual(len(first),1)
        self.assertEqual(len(second),1)
        self.assertNotEqual(first[0]["id"],second[0]["id"])
        self.assertEqual([first[0]["kind"],second[0]["kind"]],["AMOUNT","AMOUNT"])
