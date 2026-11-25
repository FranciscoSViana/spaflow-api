package com.spaflow.customer.adapter.in.web;

import com.spaflow.customer.adapter.in.web.dto.CustomerRequest;
import com.spaflow.customer.adapter.in.web.dto.CustomerResponse;
import com.spaflow.customer.application.port.in.ManageCustomersUseCase;
import com.spaflow.shared.security.CurrentTenantProvider;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/customers")
@Tag(
        name = "Clientes",
        description = "Gestão de clientes do estabelecimento autenticado."
)
@SecurityRequirement(name = "bearerAuth")
public class CustomerController {

    private final ManageCustomersUseCase useCase;
    private final CurrentTenantProvider currentTenant;

    public CustomerController(
            ManageCustomersUseCase useCase,
            CurrentTenantProvider currentTenant
    ) {
        this.useCase = useCase;
        this.currentTenant = currentTenant;
    }

    @PostMapping
    @Operation(
            summary = "Cadastrar cliente",
            description = "Cria um cliente no tenant autenticado."
    )
    @ApiResponse(responseCode = "201", description = "Cliente cadastrado.")
    @ApiResponse(responseCode = "409", description = "Cliente já existente.")
    @PreAuthorize(
            "@tenantPermissionGuard.can(authentication, 'tenant.customers.create')"
    )
    public ResponseEntity<CustomerResponse> create(
            @Valid @RequestBody CustomerRequest request
    ) {
        UUID tenantId = currentTenant.requireTenantId();

        var customer = useCase.create(
                tenantId,
                request.fullName(),
                request.phone(),
                request.email(),
                request.notes()
        );

        return ResponseEntity
                .created(URI.create(
                        "/api/v1/customers/" + customer.getId()
                ))
                .body(CustomerResponse.from(customer));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Consultar cliente por ID")
    @PreAuthorize(
            "@tenantPermissionGuard.can(authentication, 'tenant.customers.read')"
    )
    public ResponseEntity<CustomerResponse> get(
            @PathVariable UUID id
    ) {
        UUID tenantId = currentTenant.requireTenantId();

        return ResponseEntity.ok(
                CustomerResponse.from(
                        useCase.get(tenantId, id)
                )
        );
    }

    @GetMapping
    @Operation(summary = "Listar clientes")
    @PreAuthorize(
            "@tenantPermissionGuard.can(authentication, 'tenant.customers.read')"
    )
    public ResponseEntity<Page<CustomerResponse>> list(
            @RequestParam(defaultValue = "") String search,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        if (page < 0 || size < 1 || size > 100) {
            throw new IllegalArgumentException(
                    "Paginação inválida."
            );
        }

        PageRequest pageable = PageRequest.of(
                page,
                size,
                Sort.by(
                        Sort.Order.asc("fullName"),
                        Sort.Order.asc("id")
                )
        );

        Page<CustomerResponse> result = useCase.list(
                currentTenant.requireTenantId(),
                search,
                pageable
        ).map(CustomerResponse::from);

        return ResponseEntity.ok(result);
    }

    @PutMapping("/{id}")
    @Operation(summary = "Atualizar cliente")
    @PreAuthorize(
            "@tenantPermissionGuard.can(authentication, 'tenant.customers.update')"
    )
    public ResponseEntity<CustomerResponse> update(
            @PathVariable UUID id,
            @Valid @RequestBody CustomerRequest request
    ) {
        var customer = useCase.update(
                currentTenant.requireTenantId(),
                id,
                request.fullName(),
                request.phone(),
                request.email(),
                request.notes()
        );

        return ResponseEntity.ok(
                CustomerResponse.from(customer)
        );
    }
}
