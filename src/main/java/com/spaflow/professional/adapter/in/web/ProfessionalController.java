package com.spaflow.professional.adapter.in.web;

import com.spaflow.shared.application.port.out.BusinessRecordNumberQueryPort;
import com.spaflow.shared.application.port.out.BusinessRecordNumberQueryPort.TenantRecordType;
import com.spaflow.professional.domain.model.Professional;
import com.spaflow.professional.adapter.in.web.dto.*;
import com.spaflow.professional.application.port.in.ManageProfessionalsUseCase;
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
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/professionals")
@Tag(
        name = "Profissionais",
        description = "Gestão de profissionais e especialidades do spa."
)
@SecurityRequirement(name = "bearerAuth")
public class ProfessionalController {

    private final ManageProfessionalsUseCase useCase;
    private final CurrentTenantProvider currentTenant;
    private final BusinessRecordNumberQueryPort recordNumbers;

    public ProfessionalController(
            ManageProfessionalsUseCase useCase,
            CurrentTenantProvider currentTenant,
            BusinessRecordNumberQueryPort recordNumbers
    ) {
        this.useCase = useCase;
        this.currentTenant = currentTenant;
        this.recordNumbers = recordNumbers;
    }

    @PostMapping
    @Operation(summary = "Cadastrar profissional")
    @PreAuthorize(
            "@tenantPermissionGuard.can(" +
                    "authentication, 'tenant.professionals.manage')"
    )
    public ResponseEntity<ProfessionalResponse> create(
            @Valid @RequestBody ProfessionalRequest request
    ) {
        var professional = useCase.create(
                currentTenant.requireTenantId(),
                request.fullName(),
                request.email(),
                request.phone(),
                request.biography()
        );

        return ResponseEntity
                .created(URI.create(
                        "/api/v1/professionals/" + professional.id()
                ))
                .body(response(professional));
    }

    @GetMapping
    @Operation(summary = "Listar profissionais")
    @PreAuthorize(
            "@tenantPermissionGuard.can(" +
                    "authentication, 'tenant.professionals.read')"
    )
    public ResponseEntity<Page<ProfessionalResponse>> list(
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
                        Sort.Order.asc("fullName"),
                        Sort.Order.asc("id")
                )
        );

        return ResponseEntity.ok(
                responses(useCase.list(currentTenant.requireTenantId(), pageable))
        );
    }

    @GetMapping("/{id}")
    @Operation(summary = "Consultar profissional")
    @PreAuthorize(
            "@tenantPermissionGuard.can(" +
                    "authentication, 'tenant.professionals.read')"
    )
    public ResponseEntity<ProfessionalResponse> get(
            @PathVariable UUID id
    ) {
        return ResponseEntity.ok(
                response(
                        useCase.get(
                                currentTenant.requireTenantId(), id
                        )
                )
        );
    }

    @PutMapping("/{id}")
    @Operation(summary = "Atualizar profissional")
    @PreAuthorize(
            "@tenantPermissionGuard.can(" +
                    "authentication, 'tenant.professionals.manage')"
    )
    public ResponseEntity<ProfessionalResponse> update(
            @PathVariable UUID id,
            @Valid @RequestBody ProfessionalRequest request
    ) {
        return ResponseEntity.ok(
                response(
                        useCase.update(
                                currentTenant.requireTenantId(),
                                id,
                                request.fullName(),
                                request.email(),
                                request.phone(),
                                request.biography()
                        )
                )
        );
    }

    @PatchMapping("/{id}/status")
    @Operation(summary = "Ativar ou desativar profissional")
    @PreAuthorize(
            "@tenantPermissionGuard.can(" +
                    "authentication, 'tenant.professionals.manage')"
    )
    public ResponseEntity<ProfessionalResponse> changeStatus(
            @PathVariable UUID id,
            @Valid @RequestBody ProfessionalStatusRequest request
    ) {
        return ResponseEntity.ok(
                response(
                        useCase.changeStatus(
                                currentTenant.requireTenantId(),
                                id,
                                request.status()
                        )
                )
        );
    }

    @PatchMapping("/{id}/visibility")
    @Operation(
            summary = "Alterar visibilidade pública do profissional",
            description = """
                    Publica ou despublica o profissional no catálogo público.
                    Não altera seu status operacional nem cancela
                    agendamentos existentes.
                    """
    )
    @PreAuthorize(
            "@tenantPermissionGuard.can(" +
                    "authentication, 'tenant.professionals.manage')"
    )
    public ResponseEntity<ProfessionalResponse> changeVisibility(
            @PathVariable UUID id,
            @Valid @RequestBody ProfessionalVisibilityRequest request
    ) {
        return ResponseEntity.ok(
                response(
                        useCase.changeVisibility(
                                currentTenant.requireTenantId(),
                                id,
                                request.publicVisible()
                        )
                )
        );
    }

    @PostMapping("/{id}/services")
    @Operation(summary = "Associar serviço ao profissional")
    @PreAuthorize(
            "@tenantPermissionGuard.can(" +
                    "authentication, 'tenant.professionals.manage')"
    )
    public ResponseEntity<ProfessionalServiceResponse> assignService(
            @PathVariable UUID id,
            @Valid @RequestBody ProfessionalServiceRequest request
    ) {
        var association = useCase.assignService(
                currentTenant.requireTenantId(),
                id,
                request.serviceId(),
                request.customPrice(),
                request.customDurationMinutes()
        );

        return ResponseEntity
                .created(URI.create(
                        "/api/v1/professionals/" + id
                                + "/services/" + association.serviceId()
                ))
                .body(ProfessionalServiceResponse.from(association));
    }

    @GetMapping("/{id}/services")
    @Operation(summary = "Listar especialidades do profissional")
    @PreAuthorize(
            "@tenantPermissionGuard.can(" +
                    "authentication, 'tenant.professionals.read')"
    )
    public ResponseEntity<List<ProfessionalServiceResponse>> listServices(
            @PathVariable UUID id
    ) {
        return ResponseEntity.ok(
                useCase.listServices(
                                currentTenant.requireTenantId(), id
                        ).stream()
                        .map(ProfessionalServiceResponse::from)
                        .toList()
        );
    }

    @DeleteMapping("/{id}/services/{serviceId}")
    @Operation(summary = "Remover associação de serviço")
    @PreAuthorize(
            "@tenantPermissionGuard.can(" +
                    "authentication, 'tenant.professionals.manage')"
    )
    public ResponseEntity<Void> removeService(
            @PathVariable UUID id,
            @PathVariable UUID serviceId
    ) {
        useCase.removeService(
                currentTenant.requireTenantId(),
                id,
                serviceId
        );

        return ResponseEntity.noContent().build();
    }

    private Page<ProfessionalResponse> responses(Page<Professional> entries) {
        var numbers = recordNumbers.tenantNumbers(TenantRecordType.PROFESSIONAL,
                currentTenant.requireTenantId(), entries.getContent().stream().map(Professional::id).toList());
        return entries.map(entry -> ProfessionalResponse.from(entry,
                BusinessRecordNumberQueryPort.requireNumber(numbers, entry.id())));
    }

    private ProfessionalResponse response(Professional entry) {
        return ProfessionalResponse.from(entry, recordNumbers.tenantNumber(
                TenantRecordType.PROFESSIONAL, currentTenant.requireTenantId(), entry.id()));
    }
}
