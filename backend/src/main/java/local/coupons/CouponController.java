package local.coupons;

import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
class CouponController {
    private final CouponData data;
    private final JdbcTemplate db;

    CouponController(CouponData data) { this.data = data; this.db = data.db; }

    static String useStatus(boolean used, Instant from, Instant until, Instant now) {
        if (used) return "USED";
        if (!now.isBefore(until)) return "EXPIRED";
        if (now.isBefore(from)) return "UPCOMING";
        return "READY";
    }

    @GetMapping("/nearby")
    List<ObjectNode> nearby(@RequestParam double lon, @RequestParam double lat,
            @RequestParam(defaultValue="ALL") String kind, @RequestParam(defaultValue="50") int limit,
            @RequestParam(defaultValue="0") int offset, HttpServletRequest request) {
        Input.coordinate(lon,180);
        Input.coordinate(lat,90);
        if (limit < 1 || limit > 100 || offset < 0) throw Input.bad("分页参数无效");
        if (!List.of("ALL","AMOUNT","PERCENT").contains(kind)) throw Input.bad("券类型无效");
        long userId = request.getAttribute("userId") instanceof Number id ? id.longValue() : 0;
        return db.query("""
            SELECT c.*, s.store_id,s.store_name,s.distance_meters, v.id voucher_id,v.snapshot voucher_rules,v.valid_from voucher_from,
                v.valid_until voucher_until,r.voucher_id IS NOT NULL used, statement_timestamp() checked_at
            FROM campaign c
            CROSS JOIN (SELECT ST_SetSRID(ST_MakePoint(?,?),4326)::geography pt) origin
            LEFT JOIN voucher v ON v.campaign_id=c.id AND v.user_id=?
            CROSS JOIN LATERAL (
                SELECT t.id store_id,t.name store_name,ST_Distance(t.location,origin.pt) distance_meters
                FROM coupon_store t WHERE t.active AND
                    (COALESCE(v.snapshot->>'storeScope',c.store_scope)='ALL' OR
                     CASE WHEN v.id IS NULL THEN t.id=ANY(c.store_ids)
                          ELSE v.snapshot->'storeIds' @> jsonb_build_array(t.id) END)
                    -- 5 km is an inclusive boundary. Both sides of the check carry the
                    -- same 1 mm headroom: ST_DWithin lets the GiST index narrow the
                    -- candidates, and the spheroidal ST_Distance makes the final call.
                    -- Without it a store projected at exactly 5,000 m decides the demo
                    -- on a sub-millimetre rounding difference between the two functions.
                    AND ST_DWithin(t.location,origin.pt,5000.001)
                    AND ST_Distance(t.location,origin.pt) <= 5000.001
                ORDER BY distance_meters,t.id LIMIT 1
            ) s
            LEFT JOIN redemption r ON r.voucher_id=v.id
            WHERE c.online AND c.claim_start <= statement_timestamp() AND c.claim_end > statement_timestamp()
                AND (?='ALL' OR COALESCE(v.snapshot->>'kind',c.kind)=?)
                -- The list answers "what can I claim nearby". A sold-out campaign this user already
                -- holds stays visible so they can see its state; one they do not hold is no longer
                -- claimable and is left out.
                AND (c.remain_stock > 0 OR v.id IS NOT NULL)
            ORDER BY s.distance_meters,c.id LIMIT ? OFFSET ?
            """,(r,n) -> {
                Campaign campaign = Campaign.read(r);
                Long voucherId = (Long) r.getObject("voucher_id");
                ObjectNode row = voucherId == null ? data.mapper.valueToTree(campaign)
                    : (ObjectNode)data.fromJson(r.getString("voucher_rules"));
                row.put("remainStock",campaign.remainStock());
                row.put("totalStock",campaign.totalStock());
                row.put("storeId",r.getLong("store_id"));
                row.put("storeName",r.getString("store_name"));
                row.put("distanceMeters",r.getDouble("distance_meters"));
                if (voucherId != null) {
                    row.put("claimStatus","CLAIMED");
                    row.put("voucherId",voucherId);
                    row.put("useStatus",useStatus(r.getBoolean("used"),Campaign.time(r,"voucher_from"),
                        Campaign.time(r,"voucher_until"),Campaign.time(r,"checked_at")));
                } else {
                    row.put("claimStatus",campaign.remainStock() == 0 ? "SOLD_OUT" : "AVAILABLE");
                    row.putNull("voucherId");
                    row.putNull("useStatus");
                }
                return row;
            },lon,lat,userId,kind,kind,limit,offset);
    }

    @PostMapping("/campaigns/{id}/claim")
    @Transactional
    Map<String,Long> claim(@PathVariable long id, HttpServletRequest request) {
        long userId = Auth.requireUser(request);
        Campaign campaign = data.lockCampaign(id);
        var existing = db.queryForList("SELECT id FROM voucher WHERE campaign_id=? AND user_id=?",
            Long.class,id,userId);
        if (!existing.isEmpty()) return Map.of("voucherId",existing.get(0));
        // Obtain wall time only after the row lock. A request can wait past the deadline.
        Instant now = data.now();
        if (!campaign.online()) throw Input.conflict("活动已下架");
        if (now.isBefore(campaign.claimStart()) || !now.isBefore(campaign.claimEnd()))
            throw Input.conflict("当前不在领取时间内");
        if (campaign.remainStock() == 0) throw Input.conflict("优惠券已领完");
        Instant from = campaign.validDays() == null ? campaign.validFrom() : now;
        Instant until = campaign.validDays() == null ? campaign.validUntil() : now.plus(campaign.validDays(),ChronoUnit.DAYS);
        if (!now.isBefore(until)) throw Input.conflict("优惠券使用期限已过");
        long voucherId = db.queryForObject("""
            INSERT INTO voucher(campaign_id,user_id,claimed_at,valid_from,valid_until,snapshot)
            VALUES(?,?,?,?,?,?::jsonb) RETURNING id
            """,Long.class,id,userId,CouponData.stamp(now),CouponData.stamp(from),CouponData.stamp(until),data.json(campaign));
        db.update("UPDATE campaign SET remain_stock=remain_stock-1 WHERE id=?",id);
        return Map.of("voucherId",voucherId);
    }

    @GetMapping("/wallet")
    List<Map<String,Object>> wallet(HttpServletRequest request) {
        long userId = Auth.requireUser(request);
        return db.query("""
            SELECT v.*,r.voucher_id IS NOT NULL used,statement_timestamp() checked_at FROM voucher v
            LEFT JOIN redemption r ON r.voucher_id=v.id WHERE v.user_id=? ORDER BY v.claimed_at DESC,v.id DESC
            """,(r,n) -> {
                Instant from = Campaign.time(r,"valid_from"), until = Campaign.time(r,"valid_until");
                return Map.of("voucherId",r.getLong("id"),"campaign",data.fromJson(r.getString("snapshot")),
                    "useStatus",useStatus(r.getBoolean("used"),from,until,Campaign.time(r,"checked_at")),
                    "validFrom",from,"validUntil",until);
            },userId);
    }
}
