package com.spaflow.professional.application.usecase;

import com.spaflow.professional.application.exception.ProfessionalNotFoundException;
import com.spaflow.professional.application.port.out.ProfessionalRepositoryPort;
import com.spaflow.professional.application.port.out.ProfessionalServiceRepositoryPort;
import com.spaflow.professional.domain.model.Professional;
import com.spaflow.professional.domain.model.ProfessionalStatus;
import com.spaflow.service.application.port.out.SpaServiceRepositoryPort;
import com.spaflow.shared.application.port.out.ScheduleLockPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ProfessionalVisibilityApplicationServiceTest {

    private ProfessionalRepositoryPort professionals;

    private ProfessionalServiceRepositoryPort associations;

    private SpaServiceRepositoryPort services;

    private ScheduleLockPort scheduleLock;

    private ProfessionalApplicationService useCase;

    private UUID tenantId;

    private Professional professional;

    @BeforeEach
    void setup() {

        professionals = mock(
                ProfessionalRepositoryPort.class
        );

        associations = mock(
                ProfessionalServiceRepositoryPort.class
        );

        services = mock(
                SpaServiceRepositoryPort.class
        );

        scheduleLock = mock(
                ScheduleLockPort.class
        );

        useCase = new ProfessionalApplicationService(
                professionals,
                associations,
                services,
                scheduleLock
        );

        tenantId = UUID.randomUUID();

        professional = Professional.create(
                tenantId,
                "Ana Oliveira",
                "ana@spaflow.test",
                "11999999999",
                "Massoterapeuta"
        );
    }

    // =========================================================
    // VIS-APP-01 - PUBLICAÇÃO
    // =========================================================

    @Test
    void shouldPublishProfessional() {

        mockExistingProfessional(professional);
        mockSave();

        Professional result = useCase.changeVisibility(
                tenantId,
                professional.id(),
                true
        );

        assertFalse(professional.publicVisible());

        assertTrue(result.publicVisible());

        assertTrue(result.isPubliclyAvailable());

        assertEquals(
                ProfessionalStatus.ACTIVE,
                result.status()
        );

        verify(scheduleLock).acquire(tenantId);

        verify(professionals).save(result);
    }

    // =========================================================
    // VIS-APP-02 - DESPUBLICAÇÃO
    // =========================================================

    @Test
    void shouldUnpublishProfessional() {

        Professional published =
                professional.changeVisibility(true);

        mockExistingProfessional(published);
        mockSave();

        Professional result = useCase.changeVisibility(
                tenantId,
                published.id(),
                false
        );

        assertFalse(result.publicVisible());

        assertFalse(result.isPubliclyAvailable());

        assertTrue(result.canReceiveAppointments());

        assertEquals(
                ProfessionalStatus.ACTIVE,
                result.status()
        );

        verify(scheduleLock).acquire(tenantId);

        verify(professionals).save(result);
    }

    // =========================================================
    // VIS-APP-03 - PUBLICAÇÃO IDEMPOTENTE
    // =========================================================

    @Test
    void shouldNotPersistAlreadyPublishedProfessional() {

        Professional published =
                professional.changeVisibility(true);

        mockExistingProfessional(published);

        Professional result = useCase.changeVisibility(
                tenantId,
                published.id(),
                true
        );

        assertSame(published, result);

        assertEquals(
                published.updatedAt(),
                result.updatedAt()
        );

        verify(scheduleLock).acquire(tenantId);

        verify(professionals, never()).save(any());
    }

    // =========================================================
    // VIS-APP-04 - DESPUBLICAÇÃO IDEMPOTENTE
    // =========================================================

    @Test
    void shouldNotPersistAlreadyUnpublishedProfessional() {

        mockExistingProfessional(professional);

        Professional result = useCase.changeVisibility(
                tenantId,
                professional.id(),
                false
        );

        assertSame(professional, result);

        assertEquals(
                professional.updatedAt(),
                result.updatedAt()
        );

        verify(scheduleLock).acquire(tenantId);

        verify(professionals, never()).save(any());
    }

    // =========================================================
    // VIS-APP-05 - PROFISSIONAL INEXISTENTE
    // =========================================================

    @Test
    void shouldRejectNonexistentProfessional() {

        UUID nonexistentId = UUID.randomUUID();

        when(professionals.findByIdAndTenantId(
                nonexistentId,
                tenantId
        )).thenReturn(Optional.empty());

        assertThrows(
                ProfessionalNotFoundException.class,
                () -> useCase.changeVisibility(
                        tenantId,
                        nonexistentId,
                        true
                )
        );

        verify(scheduleLock).acquire(tenantId);

        verify(professionals).findByIdAndTenantId(
                nonexistentId,
                tenantId
        );

        verify(professionals, never()).save(any());
    }

    // =========================================================
    // VIS-APP-06 - ISOLAMENTO ENTRE TENANTS
    // =========================================================

    @Test
    void shouldRejectVisibilityChangeFromAnotherTenant() {

        UUID anotherTenantId = UUID.randomUUID();

        when(professionals.findByIdAndTenantId(
                professional.id(),
                anotherTenantId
        )).thenReturn(Optional.empty());

        assertThrows(
                ProfessionalNotFoundException.class,
                () -> useCase.changeVisibility(
                        anotherTenantId,
                        professional.id(),
                        true
                )
        );

        verify(scheduleLock).acquire(anotherTenantId);

        verify(professionals).findByIdAndTenantId(
                professional.id(),
                anotherTenantId
        );

        verify(professionals, never()).findByIdAndTenantId(
                professional.id(),
                tenantId
        );

        verify(professionals, never()).save(any());
    }

    // =========================================================
    // VIS-APP-07 - ORDEM DE AQUISIÇÃO DO LOCK
    // =========================================================

    @Test
    void shouldAcquireLockBeforeReadingAndSaving() {

        mockExistingProfessional(professional);
        mockSave();

        Professional result = useCase.changeVisibility(
                tenantId,
                professional.id(),
                true
        );

        InOrder order = inOrder(
                scheduleLock,
                professionals
        );

        order.verify(scheduleLock).acquire(tenantId);

        order.verify(professionals).findByIdAndTenantId(
                professional.id(),
                tenantId
        );

        order.verify(professionals).save(result);

        order.verifyNoMoreInteractions();

        verifyNoInteractions(
                associations,
                services
        );
    }

    // =========================================================
    // VIS-APP-08 - FALHA NA AQUISIÇÃO DO LOCK
    // =========================================================

    @Test
    void shouldNotReadOrPersistWhenLockAcquisitionFails() {

        IllegalStateException failure =
                new IllegalStateException(
                        "Falha simulada na aquisição do lock."
                );

        doThrow(failure)
                .when(scheduleLock)
                .acquire(tenantId);

        IllegalStateException result = assertThrows(
                IllegalStateException.class,
                () -> useCase.changeVisibility(
                        tenantId,
                        professional.id(),
                        true
                )
        );

        assertSame(failure, result);

        verify(scheduleLock).acquire(tenantId);

        verifyNoInteractions(
                professionals,
                associations,
                services
        );
    }

    // =========================================================
    // VIS-APP-09 - PRESERVAÇÃO DOS ATRIBUTOS
    // =========================================================

    @Test
    void shouldPreserveProfessionalDataWhenPublishing() {

        mockExistingProfessional(professional);
        mockSave();

        Professional result = useCase.changeVisibility(
                tenantId,
                professional.id(),
                true
        );

        assertAll(
                () -> assertEquals(
                        professional.id(),
                        result.id()
                ),
                () -> assertEquals(
                        professional.tenantId(),
                        result.tenantId()
                ),
                () -> assertEquals(
                        professional.fullName(),
                        result.fullName()
                ),
                () -> assertEquals(
                        professional.email(),
                        result.email()
                ),
                () -> assertEquals(
                        professional.phone(),
                        result.phone()
                ),
                () -> assertEquals(
                        professional.biography(),
                        result.biography()
                ),
                () -> assertEquals(
                        professional.status(),
                        result.status()
                ),
                () -> assertEquals(
                        professional.createdAt(),
                        result.createdAt()
                ),
                () -> assertTrue(
                        result.publicVisible()
                )
        );

        verify(professionals).save(result);

        verifyNoInteractions(
                associations,
                services
        );
    }

    // =========================================================
    // VIS-APP-10 - PROFISSIONAL INATIVO
    // =========================================================

    @Test
    void shouldNotMakeInactiveProfessionalPubliclyAvailable() {

        Professional inactive =
                professional.changeStatus(
                        ProfessionalStatus.INACTIVE
                );

        mockExistingProfessional(inactive);
        mockSave();

        Professional result = useCase.changeVisibility(
                tenantId,
                inactive.id(),
                true
        );

        assertTrue(result.publicVisible());

        assertFalse(result.isPubliclyAvailable());

        assertFalse(result.canReceiveAppointments());

        assertEquals(
                ProfessionalStatus.INACTIVE,
                result.status()
        );

        verify(professionals).save(result);
    }

    // =========================================================
    // MÉTODOS AUXILIARES
    // =========================================================

    private void mockExistingProfessional(
            Professional current
    ) {

        when(professionals.findByIdAndTenantId(
                current.id(),
                current.tenantId()
        )).thenReturn(Optional.of(current));
    }

    private void mockSave() {

        when(professionals.save(any(Professional.class)))
                .thenAnswer(invocation ->
                        invocation.getArgument(0)
                );
    }
}
