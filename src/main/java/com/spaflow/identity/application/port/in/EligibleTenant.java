package com.spaflow.identity.application.port.in;

import com.spaflow.identity.domain.model.TenantRole;

import java.util.Objects;
import java.util.UUID;

public record EligibleTenant(
        UUID tenantId,
        String name,
        String slug,
        TenantRole role
) {

    public EligibleTenant {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(name);
        Objects.requireNonNull(slug);
        Objects.requireNonNull(role);
    }
}
