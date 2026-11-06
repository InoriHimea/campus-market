package com.campus.market.config;

import com.campus.market.repository.UserRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 管理员禁用账号后，已登录的会话也必须立即失效：每个已认证请求按 id 查一次用户，
 * 账号被禁用或已删除则作废 Session 并跳转登录页。
 */
public class EnabledCheckFilter extends OncePerRequestFilter {

    private final UserRepository users;

    public EnabledCheckFilter(UserRepository users) {
        this.users = users;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof AppUserDetails principal
                && !users.findById(principal.getId()).map(u -> u.isEnabled()).orElse(false)) {
            SecurityContextHolder.clearContext();
            HttpSession session = request.getSession(false);
            if (session != null) {
                session.invalidate();
            }
            response.setStatus(401);
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"result\":\"disabled\"}");
            return;
        }
        chain.doFilter(request, response);
    }
}
