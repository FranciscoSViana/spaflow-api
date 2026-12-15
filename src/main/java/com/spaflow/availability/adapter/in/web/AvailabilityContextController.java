package com.spaflow.availability.adapter.in.web;

import com.spaflow.availability.adapter.in.web.dto.AvailabilityContextResponse;
import com.spaflow.shared.security.CurrentTenantProvider;
import com.spaflow.tenant.application.port.in.GetTenantUseCase;
import com.spaflow.tenant.domain.model.Tenant;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/availability/context")
public class AvailabilityContextController {

    private final CurrentTenantProvider currentTenant;

    private final GetTenantUseCase getTenantUseCase;

    public AvailabilityContextController(
            CurrentTenantProvider currentTenant,
            GetTenantUseCase getTenantUseCase
    ) {

        this.currentTenant = currentTenant;
        this.getTenantUseCase = getTenantUseCase;
    }

    @GetMapping
    @PreAuthorize(
            "@tenantPermissionGuard.can(" +
                    "authentication, " +
                    "'tenant.availability.read')"
    )
    public ResponseEntity<AvailabilityContextResponse> get() {

        UUID tenantId = currentTenant.requireTenantId();

        Tenant tenant = getTenantUseCase.execute(tenantId);

        if (!tenantId.equals(tenant.getId())) {

            throw new IllegalStateException(
                    "Inconsistent tenant context"
            );
        }

        AvailabilityContextResponse response =
                new AvailabilityContextResponse(
                        tenantId,
                        tenant.getTimezone()
                );

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(response);
    }
}
