package com.spaflow.shared.security;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.authorization.AuthorizationResult;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.stereotype.Component;

import java.util.function.Supplier;

@Component
public class PlatformMonitoringAuthorizationManager
        implements AuthorizationManager<RequestAuthorizationContext> {

    private final JdbcTemplate jdbc;

    private final PermissionAuthorizationService authorization;

    public PlatformMonitoringAuthorizationManager(
            JdbcTemplate jdbc,
            PermissionAuthorizationService authorization
    ) {

        this.jdbc = jdbc;

        this.authorization = authorization;
    }

    @Override
    public AuthorizationResult authorize(
            Supplier<? extends Authentication> authentication,
            RequestAuthorizationContext context
    ) {

        Authentication current = authentication.get();

        if (current == null
                || !current.isAuthenticated()
                || !AuthenticationContextResolver.isPlatform(current)) {

            return new AuthorizationDecision(false);
        }

        var request = context.getRequest();

        if (!"GET".equals(request.getMethod())) {

            return new AuthorizationDecision(false);
        }

        String requestUri = request.getRequestURI();

        String contextPath = request.getContextPath();

        String path = requestUri.substring(
                contextPath.length()
        );

        String permission = switch (path) {

            case "/api/v1/platform/dashboard/tenants" -> "platform.tenants.read";

            case "/api/v1/platform/audit/events" -> "platform.audit.read";

            default -> null;
        };

        if (permission == null) {

            return new AuthorizationDecision(false);
        }

        boolean authorized =
                PlatformOwnerAuthorization.isOwner(
                        current,
                        jdbc
                )
                        && authorization.can(
                        current,
                        permission,
                        null
                );

        return new AuthorizationDecision(authorized);
    }
}
