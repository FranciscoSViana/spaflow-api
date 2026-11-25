package com.spaflow.shared.security;

import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component("tenantPermissionGuard")
public class TenantPermissionGuard {

    private final CurrentTenantProvider currentTenant;
    private final PermissionAuthorizationService authorization;

    public TenantPermissionGuard(
            CurrentTenantProvider currentTenant,
            PermissionAuthorizationService authorization
    ) {
        this.currentTenant = currentTenant;
        this.authorization = authorization;
    }

    public boolean can(
            Authentication authentication,
            String permission
    ) {
        UUID tenantId = currentTenant.requireTenantId();

        return authorization.can(
                authentication,
                permission,
                tenantId
        );
    }

    public boolean canForTenant(
            Authentication authentication,
            String permission,
            UUID tenantId
    ) {
        return authorization.can(
                authentication,
                permission,
                tenantId
        );
    }
}
