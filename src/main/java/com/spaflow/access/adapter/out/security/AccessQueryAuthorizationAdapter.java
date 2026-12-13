package com.spaflow.access.adapter.out.security;

import com.spaflow.access.application.port.out.AccessQueryAuthorizationPort;
import com.spaflow.access.application.port.out.AccessQueryPort;
import com.spaflow.shared.security.AuthenticationContextResolver;
import com.spaflow.shared.security.PermissionAuthorizationService;
import com.spaflow.shared.security.PlatformOwnerAuthorization;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
public class AccessQueryAuthorizationAdapter
        implements AccessQueryAuthorizationPort {

    private static final String TENANT_ROLES_MANAGE =
            "tenant.roles.manage";

    private final AccessQueryPort queryPort;

    private final PermissionAuthorizationService authorization;

    private final JdbcTemplate jdbc;

    public AccessQueryAuthorizationAdapter(
            AccessQueryPort queryPort,
            PermissionAuthorizationService authorization,
            JdbcTemplate jdbc
    ) {
        this.queryPort = queryPort;
        this.authorization = authorization;
        this.jdbc = jdbc;
    }

    @Override
    public void requirePlatformOwner(
            Authentication authentication,
            String permission
    ) {

        requireActor(authentication);

        if (!AuthenticationContextResolver.isPlatform(
                authentication
        )) {
            throw denied();
        }

        if (!PlatformOwnerAuthorization.isOwner(
                authentication,
                jdbc
        )) {
            throw denied();
        }

        if (!authorization.can(
                authentication,
                permission,
                null
        )) {
            throw denied();
        }
    }

    @Override
    public void requireTenantOwner(
            Authentication authentication,
            UUID tenantId
    ) {

        if (tenantId == null) {
            throw denied();
        }

        UUID actorId = requireActor(authentication);

        if (AuthenticationContextResolver.isPlatform(
                authentication
        )) {

            requirePlatformTenantOwner(
                    authentication,
                    tenantId
            );

            return;
        }

        if (!AuthenticationContextResolver.isTenant(
                authentication
        )) {
            throw denied();
        }

        JwtAuthenticationToken token =
                (JwtAuthenticationToken) authentication;

        String tokenTenantId =
                token.getToken().getClaimAsString(
                        "tenant_id"
                );

        if (!tenantId.toString().equals(tokenTenantId)) {
            throw denied();
        }

        if (!queryPort.isActiveTenantOwner(
                tenantId,
                actorId
        )) {
            throw denied();
        }

        if (!authorization.can(
                authentication,
                TENANT_ROLES_MANAGE,
                tenantId
        )) {
            throw denied();
        }
    }

    private void requirePlatformTenantOwner(
            Authentication authentication,
            UUID tenantId
    ) {

        if (!PlatformOwnerAuthorization.isOwner(
                authentication,
                jdbc
        )) {
            throw denied();
        }

        if (!authorization.can(
                authentication,
                TENANT_ROLES_MANAGE,
                tenantId
        )) {
            throw denied();
        }
    }

    private UUID requireActor(
            Authentication authentication
    ) {

        if (!(authentication instanceof JwtAuthenticationToken token)
                || !token.isAuthenticated()) {

            throw denied();
        }

        try {

            return UUID.fromString(
                    token.getToken().getSubject()
            );

        } catch (IllegalArgumentException
                 | NullPointerException exception) {

            throw denied();
        }
    }

    private AccessDeniedException denied() {

        return new AccessDeniedException(
                "Consulta administrativa não autorizada."
        );
    }
}
