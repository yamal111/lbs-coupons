package local.coupons;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Cache policy for the static frontend.
 *
 * <p>Vite writes content-hashed names under {@code /assets}, so those bytes can never
 * change for a given URL and are cached for a year. {@code index.html} must revalidate
 * on every visit: after a deploy the old HTML would otherwise point at chunks that no
 * longer exist, which leaves the SPA stuck on a blank page.
 */
@Component
public class WebAssets extends OncePerRequestFilter {
    private static final String ASSETS_PREFIX = "/assets/";
    private static final String IMMUTABLE = "public, max-age=31536000, immutable";
    private static final String REVALIDATE = "no-cache";

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
        throws IOException, ServletException {
        if (!req.getRequestURI().startsWith("/api/")) {
            // Set before the resource handler runs; it only applies its own header when
            // Cache-Control is still absent.
            res.setHeader("Cache-Control",
                req.getRequestURI().startsWith(ASSETS_PREFIX) ? IMMUTABLE : REVALIDATE);
        }
        chain.doFilter(req, res);
    }
}