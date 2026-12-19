package com.spaflow.service.adapter.in.web;

import com.spaflow.shared.application.port.out.BusinessRecordNumberQueryPort;
import com.spaflow.shared.application.port.out.BusinessRecordNumberQueryPort.TenantRecordType;
import com.spaflow.service.domain.model.ServiceCategory;
import com.spaflow.service.adapter.in.web.dto.ServiceCategoryRequest;
import com.spaflow.service.adapter.in.web.dto.ServiceCategoryResponse;
import com.spaflow.service.adapter.in.web.dto.ServiceCategoryStatusRequest;
import com.spaflow.service.application.port.in.ManageServiceCatalogUseCase;
import com.spaflow.shared.security.CurrentTenantProvider;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/service-categories")
@Tag(
        name = "Categorias de Serviços",
        description = "Categorias dos procedimentos oferecidos pelo spa."
)
@SecurityRequirement(name = "bearerAuth")
public class ServiceCategoryController {

    private final ManageServiceCatalogUseCase useCase;
    private final CurrentTenantProvider currentTenant;
    private final BusinessRecordNumberQueryPort recordNumbers;

    public ServiceCategoryController(
            ManageServiceCatalogUseCase useCase,
            CurrentTenantProvider currentTenant,
            BusinessRecordNumberQueryPort recordNumbers
    ) {

        this.useCase = useCase;
        this.currentTenant = currentTenant;
        this.recordNumbers = recordNumbers;
    }

    @PostMapping
    @PreAuthorize(
            "@tenantPermissionGuard.can(" +
                    "authentication, 'tenant.services.manage')"
    )
    @Operation(summary = "Cadastrar categoria")
    public ResponseEntity<ServiceCategoryResponse> create(
            @Valid @RequestBody ServiceCategoryRequest request
    ) {

        var category = useCase.createCategory(
                currentTenant.requireTenantId(),
                request.name(),
                request.description()
        );

        return ResponseEntity
                .created(URI.create(
                        "/api/v1/service-categories/" + category.id()
                ))
                .body(response(category));
    }

    @GetMapping
    @PreAuthorize(
            "@tenantPermissionGuard.can(" +
                    "authentication, 'tenant.services.read')"
    )
    @Operation(summary = "Listar categorias")
    public ResponseEntity<List<ServiceCategoryResponse>> list() {

        return ResponseEntity.ok(
                responses(useCase.listCategories(currentTenant.requireTenantId()))
        );
    }

    @GetMapping("/{id}")
    @PreAuthorize(
            "@tenantPermissionGuard.can(" +
                    "authentication, 'tenant.services.read')"
    )
    @Operation(summary = "Consultar categoria")
    public ResponseEntity<ServiceCategoryResponse> get(
            @PathVariable UUID id
    ) {

        var category = useCase.getCategory(
                currentTenant.requireTenantId(),
                id
        );

        return ResponseEntity.ok(
                response(category)
        );
    }

    @PutMapping("/{id}")
    @PreAuthorize(
            "@tenantPermissionGuard.can(" +
                    "authentication, 'tenant.services.manage')"
    )
    @Operation(summary = "Atualizar categoria")
    public ResponseEntity<ServiceCategoryResponse> update(
            @PathVariable UUID id,
            @Valid @RequestBody ServiceCategoryRequest request
    ) {

        var category = useCase.updateCategory(
                currentTenant.requireTenantId(),
                id,
                request.name(),
                request.description()
        );

        return ResponseEntity.ok(
                response(category)
        );
    }

    @PatchMapping("/{id}/status")
    @PreAuthorize(
            "@tenantPermissionGuard.can(" +
                    "authentication, 'tenant.services.manage')"
    )
    @Operation(
            summary = "Ativar ou desativar categoria",
            description = """
                    Altera o estado operacional da categoria.
                    Categorias com serviços ativos não podem
                    ser desativadas.
                    """
    )
    public ResponseEntity<ServiceCategoryResponse> changeStatus(
            @PathVariable UUID id,
            @Valid @RequestBody ServiceCategoryStatusRequest request
    ) {

        var category = useCase.changeCategoryStatus(
                currentTenant.requireTenantId(),
                id,
                request.active()
        );

        return ResponseEntity.ok(
                response(category)
        );
    }

    private List<ServiceCategoryResponse> responses(List<ServiceCategory> entries) {
        var numbers = recordNumbers.tenantNumbers(TenantRecordType.CATEGORY,
                currentTenant.requireTenantId(), entries.stream().map(ServiceCategory::id).toList());
        return entries.stream().map(entry -> ServiceCategoryResponse.from(entry,
                BusinessRecordNumberQueryPort.requireNumber(numbers, entry.id()))).toList();
    }

    private ServiceCategoryResponse response(ServiceCategory entry) {
        return ServiceCategoryResponse.from(entry, recordNumbers.tenantNumber(
                TenantRecordType.CATEGORY, currentTenant.requireTenantId(), entry.id()));
    }
}
