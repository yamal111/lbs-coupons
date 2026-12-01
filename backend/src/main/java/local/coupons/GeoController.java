package local.coupons;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

/**
 * Reverse geocoding for the store editor: the operator picks a coordinate and the address
 * field is filled in for them.
 *
 * <p>Two keyless providers, both queried server-side so the answer is cached and the provider
 * can be swapped without touching the frontend. Photon (OpenStreetMap) is tried first because
 * it returns street-level names in Chinese; BigDataCloud is the fallback and covers the
 * administrative hierarchy when Photon has nothing at that point. Both were measured at
 * 6-9 seconds from the network this was built on, hence the generous per-provider timeout.
 *
 * <p>The lookup is best effort throughout: any failure answers {@code found=false} and the
 * operator keeps typing the address by hand, so saving a store never depends on the network.
 */
@RestController
@RequestMapping("/api")
class GeoController {
    private static final Duration PHOTON_TIMEOUT = Duration.ofSeconds(8);
    private static final Duration FALLBACK_TIMEOUT = Duration.ofSeconds(6);
    private static final String PHOTON = "https://photon.komoot.io/reverse";
    private static final String FALLBACK = "https://api.bigdatacloud.net/data/reverse-geocode-client";
    private static final int CACHE_LIMIT = 128;

    private final CouponData data;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(PHOTON_TIMEOUT).build();
    private final Map<String,String> cache = new LinkedHashMap<>(32, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String,String> eldest) {
            return size() > CACHE_LIMIT;
        }
    };

    GeoController(CouponData data) { this.data = data; }

    @GetMapping("/geocode")
    Map<String,Object> reverse(@RequestParam double lon, @RequestParam double lat) {
        Input.coordinate(lon, 180);
        Input.coordinate(lat, 90);
        String key = String.format(Locale.ROOT, "%.5f,%.5f", lat, lon);
        String address;
        synchronized (cache) { address = cache.get(key); }
        if (address == null) {
            address = lookup(lat, lon);
            synchronized (cache) { cache.put(key, address); }
        }
        Map<String,Object> result = new LinkedHashMap<>();
        result.put("found", !address.isEmpty());
        if (!address.isEmpty()) result.put("address", address);
        return result;
    }

    private String lookup(double lat, double lon) {
        String address = photon(lat, lon);
        return address.isEmpty() ? bigDataCloud(lat, lon) : address;
    }

    /**
     * Street level: 上海市黄浦区南京东路街道西藏南路.
     *
     * <p>Photon resolves to the nearest feature, which is often a building or a facility, so
     * {@code name} is only a road when the feature itself is a highway; otherwise the road
     * comes from the {@code street} property. When neither yields a road the point carries no
     * street information and the hierarchy fallback is the better answer.
     */
    private String photon(double lat, double lon) {
        try {
            JsonNode root = fetch(URI.create(PHOTON + "?lon=" + lon + "&lat=" + lat), PHOTON_TIMEOUT);
            JsonNode features = root == null ? null : root.path("features");
            if (features == null || !features.isArray() || features.isEmpty()) return "";
            JsonNode properties = features.get(0).path("properties");
            String road = properties.path("street").asText("").strip();
            if (road.isEmpty() && "highway".equals(properties.path("osm_key").asText(""))) {
                road = properties.path("name").asText("").strip();
            }
            if (road.isEmpty()) return "";
            List<String> parts = new ArrayList<>();
            add(parts, properties.path("state").asText(""));
            add(parts, properties.path("city").asText(""));
            add(parts, properties.path("district").asText(""));
            add(parts, road);
            return String.join("", parts);
        } catch (Exception offline) {
            return "";
        }
    }

    /** Fallback hierarchy: 广东省广州市天河区龙洞街道. */
    private String bigDataCloud(double lat, double lon) {
        try {
            JsonNode root = fetch(URI.create(FALLBACK + "?latitude=" + lat + "&longitude=" + lon
                + "&localityLanguage=zh-Hans"), FALLBACK_TIMEOUT);
            if (root == null) return "";
            List<String> parts = new ArrayList<>();
            add(parts, root.path("principalSubdivision").asText(""));
            add(parts, root.path("city").asText(""));
            add(parts, root.path("locality").asText(""));
            String street = "";
            for (JsonNode level : root.path("localityInfo").path("administrative")) {
                // 7 and deeper is the street-office tier in China; the coarser tiers are
                // already covered above. Only the deepest is kept: Beijing also lists planning
                // zones such as 首都功能核心区 at this depth, which are not addresses.
                if (level.path("adminLevel").asInt(0) >= 7) {
                    String name = level.path("name").asText("").strip();
                    if (!name.isEmpty()) street = name;
                }
            }
            add(parts, street);
            return String.join("", parts);
        } catch (Exception offline) {
            return "";
        }
    }

    private JsonNode fetch(URI uri, Duration timeout) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(uri).timeout(timeout)
            .header("Accept", "application/json")
            .header("User-Agent", "nearby-coupons-demo/1.0")
            .GET().build();
        HttpResponse<String> response =
            http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        return response.statusCode() == 200 ? data.mapper.readTree(response.body()) : null;
    }

    private static void add(List<String> parts, String value) {
        String name = value.strip();
        if (!name.isEmpty() && !parts.contains(name)) parts.add(name);
    }
}