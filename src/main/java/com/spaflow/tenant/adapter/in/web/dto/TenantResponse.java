
package com.spaflow.tenant.adapter.in.web.dto;

import com.spaflow.tenant.domain.model.Tenant;
import com.spaflow.tenant.domain.model.TenantStatus;

import java.time.Instant;
import java.util.UUID;

public record TenantResponse(
        UUID id,
        String name,
        String slug,
        TenantStatus status,
        String timezone,
        Instant createdAt,
        Instant updatedAt
) {

    public static TenantResponse from(Tenant tenant) {
        return new TenantResponse(
                tenant.getId(),
                tenant.getName(),
                tenant.getSlug(),
                tenant.getStatus(),
                tenant.getTimezone(),
                tenant.getCreatedAt(),
                tenant.getUpdatedAt()
        );
    }
}
