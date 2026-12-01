package local.coupons;

import jakarta.servlet.http.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.Duration;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class Auth implements ApplicationRunner {
    private static final SecureRandom RANDOM = new SecureRandom();
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(11);
    private final String dummyHash = encoder.encode(UUID.randomUUID().toString());
    private final JdbcTemplate db;
    private final boolean secure;
    private final String initialPassword;

    public Auth(JdbcTemplate db, @Value("${app.secure-cookie}") boolean secure,
                @Value("${app.admin-password}") String initialPassword) {
        this.db = db;
        this.secure = secure;
        this.initialPassword = initialPassword;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!initialPassword.isBlank()) {
            validatePassword(initialPassword);
            db.update("INSERT INTO app_user(username,password_hash,role) VALUES ('admin',?,'ADMIN') ON CONFLICT(username) DO NOTHING",
                encoder.encode(initialPassword));
        }
    }

    static String token(HttpServletRequest request) {
        if (request.getCookies() != null)
            for (Cookie c : request.getCookies())
                if ("nearby_session".equals(c.getName()) && c.getValue().length() == 43) return c.getValue();
        return null;
    }

    static String digest(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }

    public static long requireUser(HttpServletRequest request) {
        if (request.getAttribute("userId") instanceof Number id) return id.longValue();
        throw new ApiError(401, "请先登录");
    }

    record Credentials(String username, String password) {}
    record Identity(long id, String username, String role) {}

    private void validatePassword(String password) {
        if (password == null || password.length() < 8 || password.getBytes(StandardCharsets.UTF_8).length > 72)
            throw new ApiError(400, "密码至少 8 个字符，UTF-8 编码最多 72 字节");
    }

    private String name(Credentials input) {
        String name = input.username() == null ? "" : input.username().strip().toLowerCase(Locale.ROOT);
        if (!name.matches("[a-z0-9_]{3,40}")) throw new ApiError(400, "账号为 3～40 位字母、数字或下划线");
        validatePassword(input.password());
        return name;
    }

    private void cookie(HttpServletResponse res, String token, Duration age) {
        res.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from("nearby_session", token)
            .httpOnly(true).sameSite("Strict").secure(secure).path("/").maxAge(age).build().toString());
    }

    private Identity issue(Identity identity, HttpServletRequest request, HttpServletResponse res) {
        revoke(request);
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        db.update("INSERT INTO app_session(token_hash,user_id,expires_at) VALUES(?,?,clock_timestamp()+interval '12 hours')",
            digest(token), identity.id());
        cookie(res, token, Duration.ofHours(12));
        return identity;
    }

    private void revoke(HttpServletRequest req) {
        String old = token(req);
        if (old != null) db.update("DELETE FROM app_session WHERE token_hash=?", digest(old));
    }

    @PostMapping("/register")
    @Transactional
    Identity register(@RequestBody Credentials input, HttpServletRequest request, HttpServletResponse res) {
        String name = name(input);
        if ("admin".equals(name)) throw new ApiError(409, "该账号不可注册");
        var rows = db.queryForList("INSERT INTO app_user(username,password_hash,role) VALUES(?,?,'USER') ON CONFLICT DO NOTHING RETURNING id",
            Long.class, name, encoder.encode(input.password()));
        if (rows.isEmpty()) throw new ApiError(409, "账号已存在");
        return issue(new Identity(rows.get(0), name, "USER"), request, res);
    }

    @PostMapping("/login")
    @Transactional
    Identity login(@RequestBody Credentials input, HttpServletRequest request, HttpServletResponse res) {
        String name = name(input);
        var users = db.queryForList("SELECT id,password_hash,role FROM app_user WHERE username=?", name);
        String hash = users.isEmpty() ? dummyHash : (String)users.get(0).get("password_hash");
        if (!encoder.matches(input.password(), hash) || users.isEmpty()) throw new ApiError(401, "账号或密码错误");
        var user = users.get(0);
        return issue(new Identity(((Number)user.get("id")).longValue(), name, (String)user.get("role")), request, res);
    }

    @GetMapping("/me")
    Object me(HttpServletRequest req) {
        if (req.getAttribute("userId") == null) return Map.of("role","GUEST");
        return new Identity(requireUser(req), (String)req.getAttribute("username"), (String)req.getAttribute("role"));
    }

    @PostMapping("/logout")
    Object logout(HttpServletRequest req, HttpServletResponse res) {
        revoke(req);
        cookie(res, "", Duration.ZERO);
        return Map.of("role","GUEST");
    }

    @Scheduled(fixedDelay = 3600000)
    void expire() {
        db.update("DELETE FROM app_session WHERE expires_at < clock_timestamp()");
        db.update("DELETE FROM auth_attempt WHERE started < clock_timestamp() - interval '1 hour'");
    }
}
