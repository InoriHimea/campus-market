package com.campus.market.config;

import com.campus.market.service.LoginThrottleService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 在认证之前拦截处于锁定期的用户名。放在过滤器里而不是 UserDetails.isAccountNonLocked，
 * 是因为后者只对存在的账号生效，"提示已锁定"会泄露账号是否存在；这里对任何用户名一视同仁。
 * 锁定期内即使密码正确也拒绝，且不会进入认证流程，因此也不会延长锁定。
 */
public class LoginThrottleFilter extends OncePerRequestFilter {

    private final LoginThrottleService throttle;

    public LoginThrottleFilter(LoginThrottleService throttle) {
        this.throttle = throttle;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !("POST".equals(request.getMethod())
                && (request.getContextPath() + SecurityConfig.LOGIN_PATH).equals(request.getRequestURI()));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String username = request.getParameter("username");
        if (username != null && throttle.isLocked(username.trim())) {
            response.setStatus(429);
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"result\":\"locked\"}");
            return;
        }
        chain.doFilter(request, response);
    }
}
