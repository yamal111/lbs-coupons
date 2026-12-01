package local.coupons;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.util.HashSet;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
class CheckoutController {
    private final CouponData data;
    private final JdbcTemplate db;

    CheckoutController(CouponData data) { this.data = data; this.db = data.db; }

    record Amounts(long subtotalCents, long eligibleCents, long discountCents, long payableCents) {}
    record Cart(long voucherId, long storeId, UUID orderKey, Map<Long,Integer> items) {
        static Cart read(JsonNode input) {
            JsonNode lines = input.path("items");
            if (!lines.isArray() || lines.isEmpty()) throw Input.bad("请选择结算商品");
            TreeMap<Long,Integer> items = new TreeMap<>();
            for (JsonNode line : lines) {
                long id = Input.id(line,"productId");
                int quantity = (int) Input.number(line,"quantity",1,Integer.MAX_VALUE);
                try { items.merge(id,quantity,Math::addExact); }
                catch (ArithmeticException e) { throw Input.bad("商品数量过大"); }
            }
            return new Cart(Input.id(input,"voucherId"),Input.id(input,"storeId"),Input.uuid(input,"orderKey"),items);
        }
    }
    record Voucher(JsonNode campaign, Instant from, Instant until) {}
    record Product(long id, int price) {}

    @PostMapping("/quote")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    Amounts quote(@RequestBody JsonNode input, HttpServletRequest request) {
        return calculate(Auth.requireUser(request),Cart.read(input),false,null);
    }

    @PostMapping("/redeem")
    @Transactional
    Amounts redeem(@RequestBody JsonNode input, HttpServletRequest request) {
        return calculate(Auth.requireUser(request),Cart.read(input),true,input.path("expectedQuote"));
    }

    private Amounts calculate(long userId, Cart cart, boolean redeem, JsonNode confirmation) {
        Voucher voucher = db.query("""
            SELECT snapshot,valid_from,valid_until FROM voucher WHERE user_id=? AND id=?
            """ + (redeem ? " FOR UPDATE" : ""), (r,n) -> new Voucher(data.fromJson(r.getString("snapshot")),
                Campaign.time(r,"valid_from"),Campaign.time(r,"valid_until")),userId,cart.voucherId())
            .stream().findFirst().orElseThrow(() -> Input.missing("卡包中没有这张券"));
        String itemsJson = data.json(cart.items());
        if (redeem) {
            var previous = db.query("""
                SELECT voucher_id,store_id,items=?::jsonb same_items,subtotal_cents,eligible_cents,discount_cents,
                    payable_cents FROM redemption WHERE user_id=? AND order_key=?
                """,(r,n) -> {
                    if (r.getLong("voucher_id") != cart.voucherId() || r.getLong("store_id") != cart.storeId()
                            || !r.getBoolean("same_items")) throw Input.conflict("该订单编号已用于不同结算内容");
                    return new Amounts(r.getLong("subtotal_cents"),r.getLong("eligible_cents"),
                        r.getLong("discount_cents"),r.getLong("payable_cents"));
                },itemsJson,userId,cart.orderKey());
            if (!previous.isEmpty()) return previous.get(0);
        }
        boolean used = Boolean.TRUE.equals(db.queryForObject(
            "SELECT EXISTS(SELECT 1 FROM redemption WHERE voucher_id=?)",Boolean.class,cart.voucherId()));
        if (used) throw Input.conflict("优惠券已使用");
        JsonNode rules = voucher.campaign();
        if (rules.path("storeScope").asText().equals("SPECIFIED") && !ids(rules,"storeIds").contains(cart.storeId()))
            throw Input.bad("该券不适用于此门店");
        String sharedLock = redeem ? " FOR SHARE" : "";
        if (db.queryForList("SELECT id FROM coupon_store WHERE active AND id=?" + sharedLock,Long.class,
                cart.storeId()).isEmpty()) throw Input.bad("所选门店已停用或不存在");
        var products = db.query("SELECT id,price_cents FROM coupon_product WHERE active AND id=ANY(?::bigint[]) ORDER BY id"
                + sharedLock, (r,n) -> new Product(r.getLong("id"),r.getInt("price_cents")),CouponData.array(cart.items().keySet()));
        if (products.size() != cart.items().size()) throw Input.bad("订单中有已停用或不存在的商品");
        Instant now = data.now();
        if (now.isBefore(voucher.from())) throw Input.conflict("优惠券尚未生效");
        if (!now.isBefore(voucher.until())) throw Input.conflict("优惠券已过期");
        boolean all = rules.path("productScope").asText().equals("ALL");
        var eligibleIds = ids(rules,"productIds");
        long subtotal = 0, eligible = 0;
        boolean hasEligibleItem = false;
        try {
            for (Product product : products) {
                long line = (long) product.price() * cart.items().get(product.id());
                subtotal = Math.addExact(subtotal,line);
                if (all || eligibleIds.contains(product.id())) {
                    eligible = Math.addExact(eligible,line);
                    hasEligibleItem = true;
                }
            }
        } catch (ArithmeticException e) { throw Input.bad("订单金额过大"); }
        if (!hasEligibleItem) throw Input.bad("订单中没有适用商品");
        if (eligible < rules.path("thresholdCents").longValue()) throw Input.bad("适用商品金额未达到使用门槛");
        long value = rules.path("value").longValue();
        long reduction = 100 - value;
        long discount = rules.path("kind").asText().equals("AMOUNT") ? Math.min(value,eligible)
            : (eligible / 100) * reduction + (eligible % 100) * reduction / 100;
        Amounts result = new Amounts(subtotal,eligible,discount,subtotal-discount);
        if (redeem) {
            if (!confirmation.isObject()) throw Input.bad("请先试算并确认订单金额");
            Amounts confirmed = new Amounts(Input.number(confirmation,"subtotalCents",0,Long.MAX_VALUE),
                Input.number(confirmation,"eligibleCents",0,Long.MAX_VALUE),
                Input.number(confirmation,"discountCents",0,Long.MAX_VALUE),
                Input.number(confirmation,"payableCents",0,Long.MAX_VALUE));
            if (!result.equals(confirmed)) throw Input.conflict("商品价格或优惠金额已变化，请重新试算");
            int inserted = db.update("""
                INSERT INTO redemption(voucher_id,user_id,order_key,store_id,items,subtotal_cents,eligible_cents,
                    discount_cents,payable_cents) VALUES(?,?,?,?,?::jsonb,?,?,?,?) ON CONFLICT DO NOTHING
                """,cart.voucherId(),userId,cart.orderKey(),cart.storeId(),itemsJson,subtotal,eligible,discount,result.payableCents());
            if (inserted == 0) throw Input.conflict("订单编号或优惠券已用于其他结算");
        }
        return result;
    }

    private static HashSet<Long> ids(JsonNode rules, String field) {
        HashSet<Long> ids = new HashSet<>();
        rules.path(field).forEach(id -> ids.add(id.longValue()));
        return ids;
    }
}
