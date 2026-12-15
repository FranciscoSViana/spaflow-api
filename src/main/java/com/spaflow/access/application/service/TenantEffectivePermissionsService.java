package com.spaflow.access.application.service;

import com.spaflow.access.application.port.in.GetTenantEffectivePermissionsUseCase;
import com.spaflow.access.application.port.out.TenantPermissionCatalogPort;
import com.spaflow.access.domain.model.TenantEffectivePermissions;
import com.spaflow.shared.security.AuthenticationContextResolver;
import com.spaflow.shared.security.PermissionAuthorizationService;
import com.spaflow.shared.security.TenantAuthorizationService;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class TenantEffectivePermissionsService
        implements GetTenantEffectivePermissionsUseCase {

    private final TenantAuthorizationService tenantAuthorization;

    private final PermissionAuthorizationService permissionAuthorization;

    private final TenantPermissionCatalogPort permissionCatalog;

    public TenantEffectivePermissionsService(
            TenantAuthorizationService tenantAuthorization,
            PermissionAuthorizationService permissionAuthorization,
            TenantPermissionCatalogPort permissionCatalog
    ) {

        this.tenantAuthorization = tenantAuthorization;

        this.permissionAuthorization = permissionAuthorization;

        this.permissionCatalog = permissionCatalog;
    }

    @Override
    @Transactional(
            readOnly = true,
            isolation = Isolation.REPEATABLE_READ
    )
    public TenantEffectivePermissions execute(
            Authentication authentication
    ) {

        JwtAuthenticationToken token =
                requireTenantAuthentication(authentication);

        UUID userId = requireUuid(
                token.getToken().getSubject()
        );

        UUID tenantId = requireUuid(
                token.getToken()
                        .getClaimAsString("tenant_id")
        );

        if (!tenantAuthorization.canAccess(authentication)) {

            throw accessDenied();
        }

        List<String> candidates =
                permissionCatalog.findTenantPermissionCodes();

        List<String> effectivePermissions =
                new ArrayList<>();

        for (String permission : candidates.stream()
                .distinct()
                .sorted()
                .toList()) {

            if (permissionAuthorization.can(
                    authentication,
                    permission,
                    tenantId
            )) {

                effectivePermissions.add(permission);
            }
        }

        return new TenantEffectivePermissions(
                userId,
                tenantId,
                effectivePermissions
        );
    }

    private JwtAuthenticationToken requireTenantAuthentication(
            Authentication authentication
    ) {

        if (!(authentication
                instanceof JwtAuthenticationToken token)
                || !token.isAuthenticated()
                || !AuthenticationContextResolver
                .isTenant(authentication)) {

            throw accessDenied();
        }

        return token;
    }

    private UUID requireUuid(
            String value
    ) {

        if (value == null || value.isBlank()) {

            throw accessDenied();
        }

        try {

            UUID uuid = UUID.fromString(value);

            if (!uuid.toString().equals(value)) {

                throw accessDenied();
            }

            if (uuid.equals(new UUID(0L, 0L))) {

                throw accessDenied();
            }

            return uuid;

        } catch (IllegalArgumentException exception) {

            throw accessDenied();
        }
    }

    private AccessDeniedException accessDenied() {

        return new AccessDeniedException(
                "Acesso não autorizado."
        );
    }
}
