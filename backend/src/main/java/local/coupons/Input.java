package local.coupons;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

final class Input {
    private Input() {}

    static ApiError bad(String message) { return new ApiError(400, message); }
    static ApiError conflict(String message) { return new ApiError(409, message); }
    static ApiError missing(String message) { return new ApiError(404, message); }

    static String text(JsonNode body, String key, int maxLength) {
        JsonNode field = body.path(key);
        if (!field.isTextual() || field.asText().isBlank() || field.asText().strip().length() > maxLength)
            throw bad(key + " 为空或过长");
        return field.asText().strip();
    }

    static String choice(JsonNode body, String key, String... choices) {
        String value = text(body, key, 20);
        if (!Set.of(choices).contains(value)) throw bad(key + " 取值无效");
        return value;
    }

    static long number(JsonNode body, String key, long min, long max) {
        JsonNode field = body.path(key);
        if (!field.isIntegralNumber() || !field.canConvertToLong()
                || field.longValue() < min || field.longValue() > max)
            throw bad(key + " 须为范围内的整数");
        return field.longValue();
    }

    static int cents(JsonNode body, String key) {
        return (int) number(body, key, 0, Integer.MAX_VALUE);
    }

    static long id(JsonNode body, String key) {
        return number(body, key, 1, Long.MAX_VALUE);
    }

    static boolean flag(JsonNode body, String key, boolean fallback) {
        if (!body.has(key)) return fallback;
        if (!body.path(key).isBoolean()) throw bad(key + " 须为布尔值");
        return body.get(key).booleanValue();
    }

    static double coordinate(double number, double limit) {
        if (!Double.isFinite(number) || Math.abs(number) > limit) throw bad("经纬度超出范围");
        return number;
    }

    static double coordinate(JsonNode body, String key, double limit) {
        if (!body.path(key).isNumber()) throw bad("请填写有效经纬度");
        return coordinate(body.get(key).doubleValue(), limit);
    }

    static Instant instant(JsonNode body, String key) {
        try {
            return Instant.parse(text(body, key, 64));
        } catch (DateTimeParseException e) {
            throw bad(key + " 须为带时区的 ISO 日期时间");
        }
    }

    static UUID uuid(JsonNode body, String key) {
        String input = text(body, key, 36);
        try {
            UUID uuid = UUID.fromString(input);
            if (!uuid.toString().equalsIgnoreCase(input)) throw new IllegalArgumentException();
            return uuid;
        } catch (IllegalArgumentException e) {
            throw bad(key + " 须为 UUID");
        }
    }

    static List<Long> scopeIds(JsonNode body, String key, String scope) {
        if (scope.equals("ALL")) return List.of();
        JsonNode array = body.path(key);
        if (!array.isArray() || array.isEmpty()) throw bad("指定范围时须选择至少一项");
        TreeSet<Long> ids = new TreeSet<>();
        for (JsonNode id : array) {
            if (!id.isIntegralNumber() || !id.canConvertToLong() || id.longValue() < 1)
                throw bad(key + " 包含无效编号");
            ids.add(id.longValue());
        }
        return List.copyOf(ids);
    }
}
