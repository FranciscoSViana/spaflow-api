package com.spaflow.tenant.adapter.in.web.dto;

import com.spaflow.tenant.domain.model.TenantDomain;

import java.time.Instant;
import java.util.UUID;

public record TenantDomainResponse(
        UUID id,
        UUID tenantId,
        String hostname,
        boolean primary,
        Instant verifiedAt,
        Instant createdAt
) {
    public static TenantDomainResponse from(
            TenantDomain domain
    ) {
        return new TenantDomainResponse(
                domain.id(),
                domain.tenantId(),
                domain.hostname(),
                domain.primary(),
                domain.verifiedAt(),
                domain.createdAt()
        );
    }
}
