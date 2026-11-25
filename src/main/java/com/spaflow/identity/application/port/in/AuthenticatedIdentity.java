package com.spaflow.identity.application.port.in;

import com.spaflow.identity.domain.model.TenantRole;

import java.util.UUID;

public record AuthenticatedIdentity(
        UUID userId,
        UUID tenantId,
        String email,
        String fullName,
        TenantRole role
) {
}
