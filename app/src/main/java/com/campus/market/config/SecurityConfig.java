package com.campus.market.config;

import com.campus.market.repository.UserRepository;
import com.campus.market.service.LoginThrottleService;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.boot.actuate.autoconfigure.security.servlet.EndpointRequest;
import org.springframework.boot.actuate.health.HealthEndpoint;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;

/**
 * 后端只输出 JSON，不渲染页面，所以这里没有登录页、没有重定向：
 * 未登录 401，角色不足 403，登录成功/失败都是带状态码的 JSON，由前端决定怎么提示。
 * 会话 Cookie（HttpOnly、SameSite=Lax）+ CSRF 令牌：前端先 GET /api/csrf 取令牌，之后每个写请求带 X-CSRF-TOKEN 头。
 */
@Configuration
public class SecurityConfig {

    public static final String LOGIN_PATH = "/api/auth/login";
    public static final String LOGOUT_PATH = "/api/auth/logout";

    /** 后端响应不含任何可执行内容：禁止一切脚本、样式、嵌入。图片由 /uploads 提供，由前端页面引用，不受本响应头约束。 */
    static final String CSP = "default-src 'none'; frame-ancestors 'none'; base-uri 'none'";

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    private static void json(HttpServletResponse res, int status, String body) throws IOException {
        res.setStatus(status);
        res.setContentType("application/json;charset=UTF-8");
        res.getWriter().write(body);
    }

    @Bean
    SecurityFilterChain filterChain(HttpSecurity http, UserRepository users, LoginThrottleService throttle,
                                   AdminAuthorizationManager adminAuthorization,
                                   com.campus.market.service.AdminDenialAuditService denialAudits)
            throws Exception {
        http
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(EndpointRequest.to(HealthEndpoint.class)).permitAll()
                        .requestMatchers("/uploads/**", "/error").permitAll()
                        .requestMatchers("/api/csrf", "/api/auth/register", LOGIN_PATH).permitAll()
                        .requestMatchers("/api/categories", "/api/announcements", "/api/meetup-points").permitAll()
                        .requestMatchers("/api/items", "/api/items/{id:\\d+}", "/api/items/{id:\\d+}/comments").permitAll()
                        .requestMatchers(org.springframework.http.HttpMethod.GET, "/api/users/{id:\\d+}/reviews", "/api/users/{id:\\d+}/credit").permitAll()
                        .requestMatchers(org.springframework.http.HttpMethod.POST, "/api/analytics/events").permitAll()
                        .requestMatchers("/api/admin/**").access(adminAuthorization)
                        .anyRequest().authenticated())
                .headers(h -> h
                        .contentSecurityPolicy(csp -> csp.policyDirectives(CSP))
                        .referrerPolicy(r -> r.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.SAME_ORIGIN))
                        .frameOptions(f -> f.deny())
                        .permissionsPolicyHeader(p -> p.policy("camera=(), microphone=(), geolocation=()")))
                .formLogin(form -> form
                        .loginProcessingUrl(LOGIN_PATH)
                        .successHandler((req, res, auth) -> json(res, 200, "{\"result\":\"ok\"}"))
                        .failureHandler((req, res, ex) -> {
                            boolean disabled = ex instanceof DisabledException;
                            json(res, disabled ? 403 : 401, "{\"result\":\"" + (disabled ? "disabled" : "error") + "\"}");
                        })
                        .permitAll())
                .logout(logout -> logout
                        .logoutUrl(LOGOUT_PATH)
                        .logoutSuccessHandler((req, res, auth) -> res.setStatus(HttpStatus.NO_CONTENT.value())))
                .exceptionHandling(e -> e
                        .authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED))
                        .accessDeniedHandler((req, res, ex) -> {
                            if (ex instanceof org.springframework.security.web.csrf.CsrfException) {
                                var authentication = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
                                if (req.getRequestURI().startsWith(req.getContextPath() + "/api/admin/")
                                        && (authentication == null || !(authentication.getPrincipal() instanceof AppUserDetails))) {
                                    json(res, 401, "{\"message\":\"请先登录\"}");
                                    return;
                                }
                                json(res, 403, "{\"message\":\"请求令牌失效\",\"code\":\"CSRF_INVALID\"}");
                                return;
                            }
                            var auth = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
                            if (auth != null && auth.getPrincipal() instanceof AppUserDetails principal) {
                                denialAudits.record(principal.getId(), req.getMethod(), req.getRequestURI());
                            }
                            json(res, 403, "{\"message\":\"无权访问\",\"code\":\"ADMIN_PERMISSION_DENIED\"}");
                        }))
                .httpBasic(AbstractHttpConfigurer::disable)
                .addFilterBefore(new LoginThrottleFilter(throttle), UsernamePasswordAuthenticationFilter.class)
                .addFilterAfter(new EnabledCheckFilter(users), AnonymousAuthenticationFilter.class);
        return http.build();
    }
}
