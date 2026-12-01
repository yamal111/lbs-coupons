package local.coupons;

import com.fasterxml.jackson.databind.JsonNode;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin")
class CampaignAdminController {
    private final CouponData data;
    private final JdbcTemplate db;

    CampaignAdminController(CouponData data) { this.data = data; this.db = data.db; }

    @GetMapping("/campaigns")
    List<Campaign> campaigns() {
        return db.query("SELECT * FROM campaign ORDER BY id DESC", (r,n) -> Campaign.read(r));
    }

    @GetMapping("/claims")
    List<Map<String,Object>> claims() {
        return db.query("""
            SELECT v.id, u.username, v.claimed_at, v.snapshot->>'name' campaign_name
            FROM voucher v JOIN app_user u ON u.id=v.user_id ORDER BY v.claimed_at DESC,v.id DESC
            """,(r,n) -> Map.of("voucherId",r.getLong("id"),"username",r.getString("username"),
                "campaignName",r.getString("campaign_name"),"claimedAt",Campaign.time(r,"claimed_at")));
    }

    private void checkReferences(Campaign campaign) {
        if (!campaign.storeIds().isEmpty() && db.queryForObject(
                "SELECT count(*) FROM coupon_store WHERE id=ANY(?::bigint[])",Integer.class,
                CouponData.array(campaign.storeIds())) != campaign.storeIds().size())
            throw Input.bad("活动包含不存在的门店");
        if (!campaign.productIds().isEmpty() && db.queryForObject(
                "SELECT count(*) FROM coupon_product WHERE id=ANY(?::bigint[])",Integer.class,
                CouponData.array(campaign.productIds())) != campaign.productIds().size())
            throw Input.bad("活动包含不存在的商品");
    }

    private static int bindRules(PreparedStatement p, Campaign c) throws SQLException {
        int i = 1;
        p.setString(i++,c.name());
        p.setString(i++,c.kind());
        p.setInt(i++,c.value());
        p.setInt(i++,c.thresholdCents());
        p.setString(i++,c.storeScope());
        p.setString(i++,c.productScope());
        p.setString(i++,CouponData.array(c.storeIds()));
        p.setString(i++,CouponData.array(c.productIds()));
        p.setTimestamp(i++,CouponData.stamp(c.claimStart()));
        p.setTimestamp(i++,CouponData.stamp(c.claimEnd()));
        p.setTimestamp(i++,CouponData.stamp(c.validFrom()));
        p.setTimestamp(i++,CouponData.stamp(c.validUntil()));
        p.setObject(i++,c.validDays(),java.sql.Types.INTEGER);
        p.setBoolean(i++,c.online());
        return i;
    }

    @PostMapping("/campaigns")
    @Transactional
    Campaign create(@RequestBody JsonNode input) {
        Campaign c = Campaign.fromInput(input,Input.cents(input,"totalStock"),false);
        checkReferences(c);
        return db.query("""
            INSERT INTO campaign(name,kind,value,threshold_cents,store_scope,product_scope,store_ids,product_ids,
                claim_start,claim_end,valid_from,valid_until,valid_days,online,total_stock,remain_stock)
            VALUES(?,?,?,?,?,?,?::bigint[],?::bigint[],?,?,?,?,?,?,?,?) RETURNING *
            """, p -> {
                int i = bindRules(p,c);
                p.setInt(i++,c.totalStock());
                p.setInt(i,c.totalStock());
            },(r,n) -> Campaign.read(r)).get(0);
    }

    @PostMapping("/campaigns/{id}")
    @Transactional
    Campaign edit(@PathVariable long id, @RequestBody JsonNode input) {
        Campaign current = data.lockCampaign(id);
        if (Input.id(input,"version") != current.version()) throw Input.conflict("活动已被修改，请刷新后重试");
        Campaign c = Campaign.fromInput(input,current.totalStock(),current.online());
        checkReferences(c);
        return db.query("""
            UPDATE campaign SET name=?,kind=?,value=?,threshold_cents=?,store_scope=?,product_scope=?,
                store_ids=?::bigint[],product_ids=?::bigint[],claim_start=?,claim_end=?,valid_from=?,
                valid_until=?,valid_days=?,online=?,version=version+1 WHERE id=? RETURNING *
            """,p -> p.setLong(bindRules(p,c),id),(r,n) -> Campaign.read(r)).get(0);
    }

    @PostMapping("/campaigns/{id}/online")
    @Transactional
    Campaign online(@PathVariable long id, @RequestBody JsonNode input) {
        if (!input.has("online")) throw Input.bad("请提供上下架状态");
        boolean online = Input.flag(input,"online",false);
        Campaign current = data.lockCampaign(id);
        if (current.online() == online) return current;
        return db.query("UPDATE campaign SET online=?, version=version+1 WHERE id=? RETURNING *",
            (r,n) -> Campaign.read(r),online,id).get(0);
    }

    record Stock(int totalStock, int remainStock) {}

    @PostMapping("/campaigns/{id}/stock")
    @Transactional
    Stock stock(@PathVariable long id, @RequestBody JsonNode input) {
        int delta = (int) Input.number(input,"delta",Integer.MIN_VALUE,Integer.MAX_VALUE);
        if (delta == 0) throw Input.bad("库存调整数量不能为零");
        String requestId = Input.text(input,"requestId",128);
        Campaign current = data.lockCampaign(id);
        var previous = db.query("""
            SELECT delta,resulting_total,resulting_remain FROM stock_adjustment WHERE campaign_id=? AND request_id=?
            """,(r,n) -> {
                if (r.getInt("delta") != delta) throw Input.conflict("同一库存请求编号已用于其他调整");
                return new Stock(r.getInt("resulting_total"),r.getInt("resulting_remain"));
            },id,requestId);
        if (!previous.isEmpty()) return previous.get(0);
        long total = (long)current.totalStock() + delta, remaining = (long)current.remainStock() + delta;
        if (remaining < 0) throw Input.conflict("可发库存不足，无法缩减已领取数量");
        if (total > Integer.MAX_VALUE) throw Input.bad("发行总量超出范围");
        Stock result = new Stock((int)total,(int)remaining);
        db.update("UPDATE campaign SET total_stock=?,remain_stock=?,version=version+1 WHERE id=?",total,remaining,id);
        db.update("""
            INSERT INTO stock_adjustment(campaign_id,request_id,delta,resulting_total,resulting_remain)
            VALUES(?,?,?,?,?)
            """,id,requestId,delta,total,remaining);
        return result;
    }
}
