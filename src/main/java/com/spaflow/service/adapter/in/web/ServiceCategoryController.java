package com.spaflow.service.adapter.in.web;

import com.spaflow.service.adapter.in.web.dto.ServiceCategoryRequest;
import com.spaflow.service.adapter.in.web.dto.ServiceCategoryResponse;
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

    public ServiceCategoryController(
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
    @Operation(
            summary = "Cadastrar categoria",
            description = "Disponível para proprietários e administradores."
    )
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
                .body(ServiceCategoryResponse.from(category));
    }

    @GetMapping
    @Operation(
            summary = "Listar categorias",
            description = "Retorna categorias do tenant autenticado."
    )
    @PreAuthorize(
            "@tenantPermissionGuard.can(" +
                    "authentication, 'tenant.services.read')"
    )
    public ResponseEntity<List<ServiceCategoryResponse>> list() {
        return ResponseEntity.ok(
                useCase.listCategories(currentTenant.requireTenantId())
                        .stream()
                        .map(ServiceCategoryResponse::from)
                        .toList()
        );
    }
}
