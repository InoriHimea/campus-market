package com.campus.market.config;

import com.campus.market.domain.AdminPermission;
import com.campus.market.domain.AdminRole;
import com.campus.market.repository.UserRepository;
import java.util.List;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.stereotype.Component;

/** Explicit method/path allowlist: new admin endpoints are denied until classified. */
@Component
public class AdminAuthorizationManager implements AuthorizationManager<RequestAuthorizationContext> {
    private record Route(String method, Pattern path, AdminPermission permission) {
        Route(String method, String path, AdminPermission permission) { this(method, Pattern.compile(path), permission); }
        boolean matches(String method, String path) { return this.method.equals(method) && this.path.matcher(path).matches(); }
    }
    private static final List<Route> ROUTES = List.of(
            new Route("GET", "/api/admin/(dashboard|stats)", AdminPermission.DASHBOARD),
            new Route("GET", "/api/admin/audit", AdminPermission.AUDIT),
            new Route("GET", "/api/admin/ledger", AdminPermission.LEDGER),
            new Route("PUT", "/api/admin/users/[0-9]+/admin-role", AdminPermission.ROLE_MANAGE),
            new Route("GET", "/api/admin/users", AdminPermission.USERS),
            new Route("POST", "/api/admin/users/[0-9]+/(enable|disable)", AdminPermission.USERS),
            new Route("GET", "/api/admin/(items/pending|seller-applications|moderation/queue)", AdminPermission.REVIEW),
            new Route("GET", "/api/admin/moderation/queue/[0-9]+/image", AdminPermission.REVIEW),
            new Route("POST", "/api/admin/items/batch-approve", AdminPermission.REVIEW),
            new Route("POST", "/api/admin/(items|seller-applications|moderation/queue)/[0-9]+/(approve|reject)", AdminPermission.REVIEW),
            new Route("GET", "/api/admin/(reports|appeals)", AdminPermission.SUPPORT),
            new Route("POST", "/api/admin/(reports|appeals)/[0-9]+/resolve", AdminPermission.SUPPORT),
            new Route("GET", "/api/admin/(announcements|meetup-points|moderation/words)", AdminPermission.CONFIG),
            new Route("POST", "/api/admin/(categories|announcements|meetup-points|moderation/words)", AdminPermission.CONFIG),
            new Route("PUT", "/api/admin/(categories|moderation/words)/[0-9]+", AdminPermission.CONFIG),
            new Route("DELETE", "/api/admin/(categories|announcements|moderation/words)/[0-9]+", AdminPermission.CONFIG),
            new Route("POST", "/api/admin/meetup-points/[0-9]+/(enable|disable)", AdminPermission.CONFIG),
            new Route("GET", "/api/admin/operations", AdminPermission.INTEGRATION),
            new Route("GET", "/api/admin/integration/(status|identity|push|analytics|unsupported|review/rules)", AdminPermission.INTEGRATION),
            new Route("POST", "/api/admin/integration/(verification-code|review/text|review/image|push)", AdminPermission.INTEGRATION));
    private final UserRepository users;
    public AdminAuthorizationManager(UserRepository users) { this.users = users; }

    @Override
    public AuthorizationDecision check(Supplier<Authentication> authentication, RequestAuthorizationContext context) {
        Authentication auth = authentication.get();
        if (auth == null || !(auth.getPrincipal() instanceof AppUserDetails principal)) return new AuthorizationDecision(false);
        var user = users.findById(principal.getId()).orElse(null);
        if (user == null || !user.isEnabled()) return new AuthorizationDecision(false);
        var request = context.getRequest();
        String path = request.getRequestURI().substring(request.getContextPath().length());
        String method = request.getMethod();
        if (method.equals("GET") && path.equals("/api/admin/permissions"))
            return new AuthorizationDecision(user.getAdminRole() != AdminRole.NONE);
        var permissions = user.getAdminRole().permissions();
        if (method.equals("GET") && path.equals("/api/admin/moderation/words") && permissions.contains(AdminPermission.REVIEW))
            return new AuthorizationDecision(true);
        for (Route route : ROUTES) {
            if (route.matches(method, path)) return new AuthorizationDecision(permissions.contains(route.permission()));
        }
        return new AuthorizationDecision(false);
    }
}
