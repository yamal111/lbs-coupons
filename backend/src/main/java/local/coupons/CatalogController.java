package local.coupons;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
class CatalogController {
    private final JdbcTemplate db;
    private static final String STORES = """
        SELECT id, name, address, ST_X(location::geometry) lon, ST_Y(location::geometry) lat, active
        FROM coupon_store
        """;
    private static final String PRODUCTS = """
        SELECT id, name, price_cents AS "priceCents", active FROM coupon_product
        """;

    CatalogController(JdbcTemplate db) { this.db = db; }

    @GetMapping("/catalog")
    Map<String,Object> catalog() {
        var stores = db.queryForList(STORES + " ORDER BY id");
        var products = db.queryForList(PRODUCTS + " ORDER BY id");
        var points = db.queryForList("""
            SELECT name, ST_X(pt::geometry) lon, ST_Y(pt::geometry) lat
            FROM (SELECT name, ord, ST_Project(ST_SetSRID(ST_MakePoint(121.4737,31.2304),4326)::geography,
                    meters, radians(azimuth)) pt
                FROM (VALUES (1,'上海人民广场',0.0,0.0), (2,'江畔社区',8300.0,40.0),
                    (3,'距人民广场 4,999 米',4999.0,180.0), (4,'距人民广场 5,000 米',5000.0,180.0),
                    (5,'距人民广场 5,001 米',5001.0,180.0), (6,'远郊演示点',30000.0,180.0))
                    AS p(ord,name,meters,azimuth)) projected ORDER BY ord
            """);
        return Map.of("stores",stores,"products",products,"points",points);
    }

    @PostMapping("/admin/stores")
    @Transactional
    Map<String,Object> store(@RequestBody JsonNode body) {
        String name = Input.text(body,"name",100);
        String address = Input.text(body,"address",250);
        double lon = Input.coordinate(body,"lon",180), lat = Input.coordinate(body,"lat",90);
        boolean active = Input.flag(body,"active",true);
        long id;
        if (body.hasNonNull("id")) {
            id = Input.id(body,"id");
            int count = db.update("""
                UPDATE coupon_store SET name=?,address=?,location=ST_SetSRID(ST_MakePoint(?,?),4326)::geography,
                    active=? WHERE id=?
                """,name,address,lon,lat,active,id);
            if (count == 0) throw Input.missing("门店不存在");
        } else {
            id = db.queryForObject("""
                INSERT INTO coupon_store(name,address,location,active)
                VALUES (?,?,ST_SetSRID(ST_MakePoint(?,?),4326)::geography,?) RETURNING id
                """, Long.class,name,address,lon,lat,active);
        }
        return db.queryForMap(STORES + " WHERE id=?",id);
    }

    @PostMapping("/admin/products")
    @Transactional
    Map<String,Object> product(@RequestBody JsonNode body) {
        String name = Input.text(body,"name",100);
        int price = Input.cents(body,"priceCents");
        boolean active = Input.flag(body,"active",true);
        long id;
        if (body.hasNonNull("id")) {
            id = Input.id(body,"id");
            int count = db.update("UPDATE coupon_product SET name=?,price_cents=?,active=? WHERE id=?",
                name,price,active,id);
            if (count == 0) throw Input.missing("商品不存在");
        } else {
            id = db.queryForObject("INSERT INTO coupon_product(name,price_cents,active) VALUES (?,?,?) RETURNING id",
                Long.class,name,price,active);
        }
        return db.queryForMap(PRODUCTS + " WHERE id=?",id);
    }
}
