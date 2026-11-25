package com.spaflow.tenant.application.usecase;

import com.spaflow.tenant.application.exception.TenantNotFoundException;
import com.spaflow.tenant.application.port.in.ReconcileTenantAccessUseCase;
import com.spaflow.tenant.application.port.out.TenantAccessAuditPort;
import com.spaflow.tenant.application.port.out.TenantAccessProvisioningPort;
import com.spaflow.tenant.application.port.out.TenantRepositoryPort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class ReconcileTenantAccessService implements ReconcileTenantAccessUseCase {

    private final TenantRepositoryPort tenantRepository;
    private final TenantAccessProvisioningPort provisioningPort;
    private final TenantAccessAuditPort auditPort;
    private final CurrentPlatformActorPort currentActor;

    public ReconcileTenantAccessService(
            TenantRepositoryPort tenantRepository,
            TenantAccessProvisioningPort provisioningPort,
            TenantAccessAuditPort auditPort,
            CurrentPlatformActorPort currentActor
    ) {
        this.tenantRepository = tenantRepository;
        this.provisioningPort = provisioningPort;
        this.auditPort = auditPort;
        this.currentActor = currentActor;
    }

    @Override
    @Transactional
    public void execute(UUID tenantId) {

        if (tenantId == null) {
            throw new IllegalArgumentException(
                    "O identificador do tenant é obrigatório."
            );
        }

        tenantRepository.findById(tenantId)
                .orElseThrow(
                        () -> new TenantNotFoundException(tenantId)
                );

        UUID actorUserId = currentActor.requireUserId();

        provisioningPort.provision(tenantId);

        auditPort.recordReconciliation(
                actorUserId,
                tenantId
        );
    }
}
