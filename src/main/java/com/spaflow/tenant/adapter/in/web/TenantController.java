package com.spaflow.tenant.adapter.in.web;

import com.spaflow.tenant.adapter.in.web.dto.CreateTenantRequest;
import com.spaflow.tenant.adapter.in.web.dto.TenantPageResponse;
import com.spaflow.tenant.adapter.in.web.dto.TenantResponse;
import com.spaflow.tenant.application.port.in.CreateTenantUseCase;
import com.spaflow.tenant.application.port.in.GetTenantUseCase;
import com.spaflow.tenant.application.port.in.ListTenantsUseCase;
import com.spaflow.shared.application.port.out.BusinessRecordNumberQueryPort;
import com.spaflow.tenant.domain.model.Tenant;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin/tenants")
public class TenantController {

    private final CreateTenantUseCase createTenantUseCase;
    private final GetTenantUseCase getTenantUseCase;
    private final ListTenantsUseCase listTenantsUseCase;
    private final BusinessRecordNumberQueryPort recordNumbers;

    public TenantController(
            CreateTenantUseCase createTenantUseCase,
            GetTenantUseCase getTenantUseCase,
            ListTenantsUseCase listTenantsUseCase,
            BusinessRecordNumberQueryPort recordNumbers
    ) {
        this.createTenantUseCase = createTenantUseCase;
        this.getTenantUseCase = getTenantUseCase;
        this.listTenantsUseCase = listTenantsUseCase;
        this.recordNumbers = recordNumbers;
    }

    @PostMapping
    @PreAuthorize(
            "@permissionAuthorization.can(" +
                    "authentication, 'platform.tenants.manage', null)"
    )
    public ResponseEntity<TenantResponse> create(
            @Valid @RequestBody CreateTenantRequest request
    ) {
        var tenant = createTenantUseCase.execute(
                request.name(),
                request.slug(),
                request.timezone()
        );

        URI location = URI.create(
                "/api/v1/admin/tenants/" + tenant.getId()
        );

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .location(location)
                .body(TenantResponse.from(tenant, recordNumbers.tenantRegistrationNumber(tenant.getId())));
    }

    @GetMapping
    @PreAuthorize(
            "@permissionAuthorization.can(" +
                    "authentication, 'platform.tenants.read', null)"
    )
    public ResponseEntity<TenantPageResponse> findAll(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size
    ) {
        var result = listTenantsUseCase.execute(page, size);

        return ResponseEntity.ok(
                TenantPageResponse.from(result, recordNumbers.tenantRegistrationNumbers(
                        result.content().stream().map(Tenant::getId).toList()))
        );
    }

    @GetMapping("/{id}")
    @PreAuthorize(
            "@permissionAuthorization.can(" +
                    "authentication, 'platform.tenants.read', null)"
    )
    public ResponseEntity<TenantResponse> findById(
            @PathVariable UUID id
    ) {
        var tenant = getTenantUseCase.execute(id);

        return ResponseEntity.ok(
                TenantResponse.from(tenant, recordNumbers.tenantRegistrationNumber(tenant.getId()))
        );
    }
}
