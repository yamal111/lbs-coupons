package local.coupons;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
class CouponData {
    final JdbcTemplate db;
    final ObjectMapper mapper;

    CouponData(JdbcTemplate db, ObjectMapper mapper) { this.db = db; this.mapper = mapper; }

    Campaign lockCampaign(long id) {
        return db.query("SELECT * FROM campaign WHERE id=? FOR UPDATE",
            (r,n) -> Campaign.read(r),id).stream().findFirst().orElseThrow(() -> Input.missing("活动不存在"));
    }

    Instant now() {
        return db.queryForObject("SELECT clock_timestamp()",Timestamp.class).toInstant();
    }

    String json(Object object) {
        try { return mapper.writeValueAsString(object); }
        catch (JsonProcessingException e) { throw new IllegalStateException(e); }
    }

    JsonNode fromJson(String input) {
        try { return mapper.readTree(input); }
        catch (JsonProcessingException e) { throw new IllegalStateException(e); }
    }

    static String array(Collection<Long> ids) {
        return ids.stream().map(String::valueOf).collect(Collectors.joining(",","{","}"));
    }

    static Timestamp stamp(Instant instant) {
        return instant == null ? null : Timestamp.from(instant);
    }
}
