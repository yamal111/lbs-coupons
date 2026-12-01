package local.coupons;

import com.fasterxml.jackson.databind.JsonNode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;

record Campaign(long id, String name, String kind, int value, int thresholdCents,
                String storeScope, String productScope, List<Long> storeIds, List<Long> productIds,
                Instant claimStart, Instant claimEnd, Instant validFrom, Instant validUntil,
                Integer validDays, int totalStock, int remainStock, boolean online, long version) {

    static Campaign read(ResultSet r) throws SQLException {
        return new Campaign(r.getLong("id"), r.getString("name"), r.getString("kind"), r.getInt("value"),
            r.getInt("threshold_cents"), r.getString("store_scope"), r.getString("product_scope"),
            Arrays.asList((Long[]) r.getArray("store_ids").getArray()),
            Arrays.asList((Long[]) r.getArray("product_ids").getArray()), time(r,"claim_start"),
            time(r,"claim_end"), time(r,"valid_from"), time(r,"valid_until"),
            (Integer) r.getObject("valid_days"), r.getInt("total_stock"), r.getInt("remain_stock"),
            r.getBoolean("online"), r.getLong("version"));
    }

    static Instant time(ResultSet r, String column) throws SQLException {
        Timestamp time = r.getTimestamp(column);
        return time == null ? null : time.toInstant();
    }

    static Campaign fromInput(JsonNode input, int stock, boolean online) {
        String kind = Input.choice(input, "kind", "AMOUNT", "PERCENT");
        int value = (int) Input.number(input, "value", 1, kind.equals("PERCENT") ? 99 : Integer.MAX_VALUE);
        String storeScope = Input.choice(input, "storeScope", "ALL", "SPECIFIED");
        String productScope = Input.choice(input, "productScope", "ALL", "SPECIFIED");
        Instant claimStart = Input.instant(input, "claimStart");
        Instant claimEnd = Input.instant(input, "claimEnd");
        if (!claimEnd.isAfter(claimStart)) throw Input.bad("领取结束时间须晚于开始时间");
        Integer validDays = null;
        Instant validFrom = null;
        Instant validUntil = null;
        if (input.hasNonNull("validDays")) {
            validDays = (int) Input.number(input, "validDays", 1, 36500);
        } else {
            validFrom = Input.instant(input, "validFrom");
            validUntil = Input.instant(input, "validUntil");
            if (!validUntil.isAfter(validFrom)) throw Input.bad("使用结束时间须晚于开始时间");
            if (validUntil.isBefore(claimEnd)) throw Input.bad("用券截止时间须覆盖整个领取期");
        }
        return new Campaign(0, Input.text(input,"name",100), kind, value, Input.cents(input,"thresholdCents"),
            storeScope, productScope, Input.scopeIds(input,"storeIds",storeScope),
            Input.scopeIds(input,"productIds",productScope), claimStart, claimEnd, validFrom, validUntil,
            validDays, stock, stock, Input.flag(input,"online",online), 0);
    }
}
