package com.spaflow.tenant.application.usecase;

import com.spaflow.tenant.application.exception.TenantNotFoundException;
import com.spaflow.tenant.application.port.out.TenantAccessAuditPort;
import com.spaflow.tenant.application.port.out.TenantAccessProvisioningPort;
import com.spaflow.tenant.application.port.out.TenantRepositoryPort;
import com.spaflow.tenant.domain.model.Tenant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class ReconcileTenantAccessServiceTest {

    private TenantRepositoryPort tenantRepository;
    private TenantAccessProvisioningPort provisioningPort;
    private TenantAccessAuditPort auditPort;
    private CurrentPlatformActorPort currentActor;

    private ReconcileTenantAccessService service;

    @BeforeEach
    void setUp() {
        tenantRepository = mock(TenantRepositoryPort.class);
        provisioningPort = mock(TenantAccessProvisioningPort.class);
        auditPort = mock(TenantAccessAuditPort.class);
        currentActor = mock(CurrentPlatformActorPort.class);

        service = new ReconcileTenantAccessService(
                tenantRepository,
                provisioningPort,
                auditPort,
                currentActor
        );
    }

    @Test
    void shouldReconcileExistingTenant() {
        UUID tenantId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();

        Tenant tenant = Tenant.create(
                "Spa do Dev",
                "spa-do-dev",
                "America/Sao_Paulo"
        );

        when(tenantRepository.findById(tenantId))
                .thenReturn(Optional.of(tenant));

        when(currentActor.requireUserId())
                .thenReturn(actorId);

        service.execute(tenantId);

        var inOrder = inOrder(
                provisioningPort,
                auditPort
        );

        inOrder.verify(provisioningPort)
                .provision(tenantId);

        inOrder.verify(auditPort)
                .recordReconciliation(actorId, tenantId);
    }

    @Test
    void shouldRejectUnknownTenant() {
        UUID tenantId = UUID.randomUUID();

        when(tenantRepository.findById(tenantId))
                .thenReturn(Optional.empty());

        assertThrows(
                TenantNotFoundException.class,
                () -> service.execute(tenantId)
        );

        verifyNoInteractions(
                provisioningPort,
                auditPort,
                currentActor
        );
    }

    @Test
    void shouldRejectNullTenantId() {
        assertThrows(
                IllegalArgumentException.class,
                () -> service.execute(null)
        );

        verifyNoInteractions(
                tenantRepository,
                provisioningPort,
                auditPort,
                currentActor
        );
    }

    @Test
    void shouldNotAuditWhenProvisioningFails() {
        UUID tenantId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();

        Tenant tenant = Tenant.create(
                "Spa do Dev",
                "spa-do-dev",
                "America/Sao_Paulo"
        );

        when(tenantRepository.findById(tenantId))
                .thenReturn(Optional.of(tenant));

        when(currentActor.requireUserId())
                .thenReturn(actorId);

        doThrow(new IllegalStateException("Falha no RBAC"))
                .when(provisioningPort)
                .provision(tenantId);

        assertThrows(
                IllegalStateException.class,
                () -> service.execute(tenantId)
        );

        verifyNoInteractions(auditPort);
    }
}
