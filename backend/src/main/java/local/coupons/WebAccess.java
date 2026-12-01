package local.coupons;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
public class WebAccess extends OncePerRequestFilter {
    private final JdbcTemplate db;
    WebAccess(JdbcTemplate db) { this.db = db; }

    private void reject(HttpServletResponse res, int status, String message) throws IOException {
        res.setStatus(status);
        res.setContentType("application/json;charset=UTF-8");
        res.getWriter().write("{\"message\":\"" + message + "\"}");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
        throws IOException, ServletException {
        String path = req.getRequestURI();
        res.setHeader("X-Content-Type-Options", "nosniff");
        res.setHeader("Referrer-Policy", "same-origin");
        res.setHeader("X-Frame-Options", "DENY");
        if (path.startsWith("/api/")) {
            res.setHeader("Cache-Control", "no-store");
            if ("POST".equals(req.getMethod()) && !"1".equals(req.getHeader("X-App-Request"))) {
                reject(res, 403, "请通过应用提交请求"); return;
            }
            if ("POST".equals(req.getMethod()) && ("/api/login".equals(path) || "/api/register".equals(path))) {
                int attempts = db.queryForObject("""
                    INSERT INTO auth_attempt(client, started, attempts) VALUES (?,clock_timestamp(),1)
                    ON CONFLICT(client) DO UPDATE SET
                      attempts=CASE WHEN auth_attempt.started < clock_timestamp()-interval '1 minute' THEN 1 ELSE auth_attempt.attempts+1 END,
                      started=CASE WHEN auth_attempt.started < clock_timestamp()-interval '1 minute' THEN clock_timestamp() ELSE auth_attempt.started END
                    RETURNING attempts
                    """, Integer.class, req.getRemoteAddr());
                if (attempts > 40) { reject(res, 429, "尝试次数较多，请一分钟后再试"); return; }
            }
            String token = Auth.token(req);
            if (token != null) {
                var users = db.queryForList("""
                    SELECT u.id,u.username,u.role FROM app_session s JOIN app_user u ON u.id=s.user_id
                    WHERE s.token_hash=? AND s.expires_at>clock_timestamp()
                    """, Auth.digest(token));
                if (!users.isEmpty()) {
                    var user = users.get(0);
                    req.setAttribute("userId", user.get("id"));
                    req.setAttribute("username", user.get("username"));
                    req.setAttribute("role", user.get("role"));
                }
            }
        }
        chain.doFilter(req, res);
    }
}
