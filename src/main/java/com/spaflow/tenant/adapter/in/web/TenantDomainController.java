package com.spaflow.tenant.adapter.in.web;

import com.spaflow.tenant.adapter.in.web.dto.CreateTenantDomainRequest;
import com.spaflow.tenant.adapter.in.web.dto.TenantDomainResponse;
import com.spaflow.tenant.application.port.in.ManageTenantDomainsUseCase;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin/tenants/{tenantId}/domains")
public class TenantDomainController {

    private final ManageTenantDomainsUseCase useCase;

    public TenantDomainController(
            ManageTenantDomainsUseCase useCase
    ) {
        this.useCase = useCase;
    }

    @PostMapping
    @PreAuthorize(
            "@tenantPermissionGuard.canForTenant(" +
                    "authentication, 'tenant.domains.manage', #tenantId)"
    )
    public ResponseEntity<TenantDomainResponse> register(
            @PathVariable UUID tenantId,
            @Valid @RequestBody CreateTenantDomainRequest request
    ) {
        var domain = useCase.register(
                tenantId,
                request.hostname()
        );

        URI location = URI.create(
                "/api/v1/admin/tenants/"
                        + tenantId
                        + "/domains/"
                        + domain.id()
        );

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .location(location)
                .body(TenantDomainResponse.from(domain));
    }

    @GetMapping
    @PreAuthorize(
            "@tenantPermissionGuard.canForTenant(" +
                    "authentication, 'tenant.domains.manage', #tenantId)"
    )
    public ResponseEntity<List<TenantDomainResponse>> list(
            @PathVariable UUID tenantId
    ) {
        var response = useCase.list(tenantId)
                .stream()
                .map(TenantDomainResponse::from)
                .toList();

        return ResponseEntity.ok(response);
    }
}
