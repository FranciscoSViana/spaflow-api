package com.spaflow.tenant.adapter.in.web;

import com.spaflow.tenant.adapter.in.web.dto.TenantSettingsRequest;
import com.spaflow.tenant.adapter.in.web.dto.TenantSettingsResponse;
import com.spaflow.tenant.application.port.in.ManageTenantSettingsUseCase;
import com.spaflow.tenant.domain.model.TenantSettings;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin/tenants/{tenantId}/settings")
public class TenantSettingsController {

    private final ManageTenantSettingsUseCase useCase;

    public TenantSettingsController(
            ManageTenantSettingsUseCase useCase
    ) {
        this.useCase = useCase;
    }

    @GetMapping
    @PreAuthorize(
            "@tenantPermissionGuard.canForTenant(" +
                    "authentication, 'tenant.settings.read', #tenantId)"
    )
    public ResponseEntity<TenantSettingsResponse> get(
            @PathVariable UUID tenantId
    ) {
        return ResponseEntity.ok(
                TenantSettingsResponse.from(useCase.get(tenantId))
        );
    }

    @PutMapping
    @PreAuthorize(
            "@tenantPermissionGuard.canForTenant(" +
                    "authentication, 'tenant.settings.manage', #tenantId)"
    )
    public ResponseEntity<TenantSettingsResponse> update(
            @PathVariable UUID tenantId,
            @Valid @RequestBody TenantSettingsRequest request
    ) {
        TenantSettings settings = new TenantSettings(
                tenantId,
                request.publicName(),
                request.logoUrl(),
                request.primaryColor(),
                request.secondaryColor(),
                request.whatsappPhone(),
                request.contactEmail(),
                request.paymentPolicy(),
                request.pendingTtlMinutes()
        );

        return ResponseEntity.ok(
                TenantSettingsResponse.from(useCase.save(settings))
        );
    }
}
