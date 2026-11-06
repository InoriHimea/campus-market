package com.campus.market.web;

import com.campus.market.config.AppUserDetails;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

final class CurrentUser {
    private CurrentUser() {}

    /** 未登录返回 null。 */
    static AppUserDetails get() {
        Authentication a = SecurityContextHolder.getContext().getAuthentication();
        return a != null && a.getPrincipal() instanceof AppUserDetails p ? p : null;
    }

    static Long idOrNull() {
        AppUserDetails p = get();
        return p == null ? null : p.getId();
    }

    static boolean isAdmin() {
        AppUserDetails p = get();
        return p != null && p.getAuthorities().stream().anyMatch(x -> x.getAuthority().equals("ROLE_ADMIN"));
    }
}
