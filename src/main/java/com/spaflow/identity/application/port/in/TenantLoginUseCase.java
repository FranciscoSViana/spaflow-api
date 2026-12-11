package com.spaflow.identity.application.port.in;

import java.util.UUID;

public interface TenantLoginUseCase {

    TenantLoginResult login(
            String email,
            String password,
            UUID requestedTenantId,
            SecurityRequestContext context
    );

    IssuedLoginSession selectTenant(
            String selectionToken,
            UUID tenantId,
            SecurityRequestContext context
    );
}
