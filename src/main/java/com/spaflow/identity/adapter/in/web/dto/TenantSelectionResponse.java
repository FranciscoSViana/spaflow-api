package com.spaflow.identity.adapter.in.web.dto;

import com.spaflow.identity.application.port.in.EligibleTenant;
import com.spaflow.identity.application.port.in.TenantLoginResult;

import java.time.Instant;
import java.util.List;

public record TenantSelectionResponse(
        String status,
        String selectionToken,
        Instant expiresAt,
        List<EligibleTenant> tenants
) {

    public static TenantSelectionResponse from(
            TenantLoginResult.SelectionRequired result
    ) {

        return new TenantSelectionResponse(
                "TENANT_SELECTION_REQUIRED",
                result.selectionToken(),
                result.expiresAt(),
                result.tenants()
        );
    }

    @Override
    public String toString() {

        return "TenantSelectionResponse["
                + "status=" + status
                + ", selectionToken=REDACTED"
                + ", expiresAt=" + expiresAt
                + ", tenants=" + tenants
                + "]";
    }
}
