package com.spaflow.tenant.adapter.in.web;

import com.spaflow.tenant.application.port.in.ReconcileTenantAccessUseCase;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin/tenants")
public class TenantAccessAdministrationController {

    private final ReconcileTenantAccessUseCase reconcileTenantAccess;

    public TenantAccessAdministrationController(
            ReconcileTenantAccessUseCase reconcileTenantAccess
    ) {
        this.reconcileTenantAccess = reconcileTenantAccess;
    }

    @PostMapping("/{tenantId}/access/provision")
    @PreAuthorize(
            "@permissionAuthorization.can(" +
                    "authentication, 'platform.roles.manage', null)"
    )
    public ResponseEntity<Void> provision(
            @PathVariable UUID tenantId
    ) {
        reconcileTenantAccess.execute(tenantId);

        return ResponseEntity.noContent().build();
    }
}
