package com.spaflow.service.adapter.in.web;

import com.spaflow.service.adapter.in.web.dto.ServiceStatusRequest;
import com.spaflow.service.adapter.in.web.dto.ServiceVisibilityRequest;
import com.spaflow.service.adapter.in.web.dto.SpaServiceRequest;
import com.spaflow.service.adapter.in.web.dto.SpaServiceResponse;
import com.spaflow.service.application.port.in.ManageServiceCatalogUseCase;
import com.spaflow.service.domain.model.ServiceStatus;
import com.spaflow.shared.security.CurrentTenantProvider;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/services")
@Tag(
        name = "Catálogo de Serviços",
        description = "Cadastro, consulta e manutenção de procedimentos."
)
@SecurityRequirement(name = "bearerAuth")
public class SpaServiceController {

    private final ManageServiceCatalogUseCase useCase;
    private final CurrentTenantProvider currentTenant;

    public SpaServiceController(
            ManageServiceCatalogUseCase useCase,
            CurrentTenantProvider currentTenant
    ) {
        this.useCase = useCase;
        this.currentTenant = currentTenant;
    }

    @PostMapping
    @PreAuthorize(
            "@tenantPermissionGuard.can(" +
                    "authentication, 'tenant.services.manage')"
    )
    @Operation(summary = "Cadastrar serviço")
    public ResponseEntity<SpaServiceResponse> create(
            @Valid @RequestBody SpaServiceRequest request
    ) {
        var service = useCase.createService(
                currentTenant.requireTenantId(),
                request.categoryId(),
                request.name(),
                request.description(),
                request.durationMinutes(),
                request.bufferBeforeMinutes(),
                request.bufferAfterMinutes(),
                request.price()
        );

        return ResponseEntity
                .created(URI.create(
                        "/api/v1/services/" + service.id()
                ))
                .body(SpaServiceResponse.from(service));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Consultar serviço")
    @PreAuthorize(
            "@tenantPermissionGuard.can(" +
                    "authentication, 'tenant.services.read')"
    )
    public ResponseEntity<SpaServiceResponse> get(
            @PathVariable UUID id
    ) {
        return ResponseEntity.ok(
                SpaServiceResponse.from(
                        useCase.getService(
                                currentTenant.requireTenantId(), id
                        )
                )
        );
    }

    @GetMapping
    @Operation(summary = "Listar serviços com filtros e paginação")
    @PreAuthorize(
            "@tenantPermissionGuard.can(" +
                    "authentication, 'tenant.services.read')"
    )
    public ResponseEntity<Page<SpaServiceResponse>> list(
            @RequestParam(defaultValue = "") String search,
            @RequestParam(required = false) UUID categoryId,
            @RequestParam(required = false) ServiceStatus status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        if (page < 0 || size < 1 || size > 100) {
            throw new IllegalArgumentException(
                    "Paginação inválida."
            );
        }

        Pageable pageable = PageRequest.of(
                page,
                size,
                Sort.by(
                        Sort.Order.asc("name"),
                        Sort.Order.asc("id")
                )
        );

        return ResponseEntity.ok(
                useCase.listServices(
                        currentTenant.requireTenantId(),
                        search,
                        categoryId,
                        status,
                        pageable
                ).map(SpaServiceResponse::from)
        );
    }

    @PutMapping("/{id}")
    @PreAuthorize(
            "@tenantPermissionGuard.can(" +
                    "authentication, 'tenant.services.manage')"
    )
    @Operation(summary = "Atualizar serviço")
    public ResponseEntity<SpaServiceResponse> update(
            @PathVariable UUID id,
            @Valid @RequestBody SpaServiceRequest request
    ) {
        var service = useCase.updateService(
                currentTenant.requireTenantId(),
                id,
                request.categoryId(),
                request.name(),
                request.description(),
                request.durationMinutes(),
                request.bufferBeforeMinutes(),
                request.bufferAfterMinutes(),
                request.price()
        );

        return ResponseEntity.ok(
                SpaServiceResponse.from(service)
        );
    }

    @PatchMapping("/{id}/status")
    @PreAuthorize(
            "@tenantPermissionGuard.can(" +
                    "authentication, 'tenant.services.manage')"
    )
    @Operation(summary = "Ativar ou desativar serviço")
    public ResponseEntity<SpaServiceResponse> changeStatus(
            @PathVariable UUID id,
            @Valid @RequestBody ServiceStatusRequest request
    ) {
        var service = useCase.changeStatus(
                currentTenant.requireTenantId(),
                id,
                request.status()
        );

        return ResponseEntity.ok(SpaServiceResponse.from(service));
    }

    @PatchMapping("/{id}/visibility")
    @PreAuthorize(
            "@tenantPermissionGuard.can(" +
                    "authentication, 'tenant.services.manage')"
    )
    @Operation(
            summary = "Alterar visibilidade pública do serviço",
            description = """
                    Publica ou despublica o serviço no catálogo público.
                    Não altera seu status operacional nem cancela
                    agendamentos existentes.
                    """
    )
    public ResponseEntity<SpaServiceResponse> changeVisibility(
            @PathVariable UUID id,
            @Valid @RequestBody ServiceVisibilityRequest request
    ) {
        var service = useCase.changeVisibility(
                currentTenant.requireTenantId(),
                id,
                request.publicVisible()
        );

        return ResponseEntity.ok(
                SpaServiceResponse.from(service)
        );
    }
}
