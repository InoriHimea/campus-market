package com.campus.market.config;

import com.campus.market.service.LoginThrottleService;
import org.springframework.context.event.EventListener;
import org.springframework.security.authentication.event.AuthenticationFailureBadCredentialsEvent;
import org.springframework.security.authentication.event.AuthenticationSuccessEvent;
import org.springframework.stereotype.Component;

/**
 * 把 Spring Security 的认证事件接到节流服务。
 * 只统计 BadCredentials（含"用户不存在"，框架默认把它隐藏成同一种异常）；
 * 账号被禁用属于另一种事件，不计入失败次数。
 */
@Component
public class LoginAttemptListener {

    /** 与 login_attempts.username 列宽一致；超长用户名不可能是真实账号，直接忽略，避免写库失败。 */
    private static final int MAX_USERNAME = 30;

    private final LoginThrottleService throttle;

    public LoginAttemptListener(LoginThrottleService throttle) {
        this.throttle = throttle;
    }

    @EventListener
    public void onBadCredentials(AuthenticationFailureBadCredentialsEvent e) {
        String name = e.getAuthentication().getName();
        if (usable(name)) {
            throttle.recordFailure(name.trim());
        }
    }

    @EventListener
    public void onSuccess(AuthenticationSuccessEvent e) {
        // 只在表单登录产生的用户名密码令牌上清零；记住我、会话恢复等不走这里。
        String name = e.getAuthentication().getName();
        if (usable(name)) {
            throttle.recordSuccess(name.trim());
        }
    }

    private static boolean usable(String name) {
        return name != null && !name.isBlank() && name.trim().length() <= MAX_USERNAME;
    }
}
