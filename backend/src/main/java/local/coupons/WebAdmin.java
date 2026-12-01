package local.coupons;

import jakarta.servlet.http.*;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.*;
import org.springframework.web.servlet.config.annotation.*;

@Configuration
public class WebAdmin implements WebMvcConfigurer {
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new HandlerInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
                Auth.requireUser(request);
                if (!"ADMIN".equals(request.getAttribute("role"))) throw new ApiError(403, "需要运营管理员权限");
                return true;
            }
        }).addPathPatterns("/api/admin/**");
    }
}
