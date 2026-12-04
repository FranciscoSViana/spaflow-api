package com.spaflow.professional.application.usecase;

import com.spaflow.professional.application.exception.ProfessionalNotFoundException;
import com.spaflow.professional.application.port.out.ProfessionalRepositoryPort;
import com.spaflow.professional.application.port.out.ProfessionalServiceRepositoryPort;
import com.spaflow.professional.domain.exception.ProfessionalDomainException;
import com.spaflow.professional.domain.model.Professional;
import com.spaflow.professional.domain.model.ProfessionalService;
import com.spaflow.professional.domain.model.ProfessionalStatus;
import com.spaflow.service.application.port.out.SpaServiceRepositoryPort;
import com.spaflow.service.domain.model.ServiceCategory;
import com.spaflow.service.domain.model.SpaService;
import com.spaflow.shared.application.port.out.ScheduleLockPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ProfessionalApplicationServiceTest {

    private static final BigDecimal SERVICE_PRICE = new BigDecimal("180.00");

    private static final BigDecimal CUSTOM_PRICE = new BigDecimal("220.00");

    private ProfessionalRepositoryPort professionals;
    private ProfessionalServiceRepositoryPort associations;
    private SpaServiceRepositoryPort services;

    private ProfessionalApplicationService useCase;

    private UUID tenantId;
    private Professional professional;
    private ServiceCategory category;

    private ScheduleLockPort scheduleLock;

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

        category = ServiceCategory.create(
                tenantId,
                "Massagens",
                "Procedimentos corporais"
        );
    }

    // =========================================================
    // CRIAÇÃO DE PROFISSIONAIS
    // =========================================================

    @Test
    void shouldCreateProfessional() {

        when(professionals.save(any(Professional.class)))
                .thenAnswer(invocation ->
                        invocation.getArgument(0)
                );

        Professional result = useCase.create(
                tenantId,
                "Ana Oliveira",
                "ana@spaflow.test",
                null,
                null
        );

        assertEquals(tenantId, result.tenantId());

        assertEquals(
                ProfessionalStatus.ACTIVE,
                result.status()
        );

        assertTrue(result.canReceiveAppointments());

        verify(professionals).save(result);
    }

    // =========================================================
    // ISOLAMENTO ENTRE TENANTS
    // =========================================================

    @Test
    void shouldNotAccessAnotherTenantProfessional() {

        UUID anotherTenantId = UUID.randomUUID();

        when(professionals.findByIdAndTenantId(
                professional.id(),
                anotherTenantId
        )).thenReturn(Optional.empty());

        assertThrows(
                ProfessionalNotFoundException.class,
                () -> useCase.get(
                        anotherTenantId,
                        professional.id()
                )
        );

        verify(professionals).findByIdAndTenantId(
                professional.id(),
                anotherTenantId
        );
    }

    // =========================================================
    // ALTERAÇÃO DE STATUS
    // =========================================================

    @Test
    void shouldDeactivateProfessional() {

        mockActiveProfessional();

        when(professionals.save(any(Professional.class)))
                .thenAnswer(invocation ->
                        invocation.getArgument(0)
                );

        Professional result = useCase.changeStatus(
                tenantId,
                professional.id(),
                ProfessionalStatus.INACTIVE
        );

        assertEquals(
                ProfessionalStatus.INACTIVE,
                result.status()
        );

        assertFalse(result.canReceiveAppointments());

        assertEquals(
                professional.id(),
                result.id()
        );

        assertEquals(
                tenantId,
                result.tenantId()
        );

        verify(professionals).save(result);
    }

    // =========================================================
    // ASSOCIAÇÃO ENTRE PROFISSIONAL E SERVIÇO
    // =========================================================

    @Test
    void shouldAssignService() {

        SpaService spaService = createSpaService(0, 0);

        mockActiveProfessional();
        mockExistingService(spaService);
        mockAssociationSave();

        ProfessionalService result = useCase.assignService(
                tenantId,
                professional.id(),
                spaService.id(),
                CUSTOM_PRICE,
                75
        );

        assertEquals(
                spaService.id(),
                result.serviceId()
        );

        assertEquals(
                CUSTOM_PRICE,
                result.customPrice()
        );

        assertEquals(
                75,
                result.customDurationMinutes()
        );

        verify(services).findByIdAndTenantId(
                spaService.id(),
                tenantId
        );

        verify(associations).save(result);
    }

    @Test
    void shouldAssignServiceWithoutCustomization() {

        SpaService spaService = createSpaService(0, 0);

        mockActiveProfessional();
        mockExistingService(spaService);
        mockAssociationSave();

        ProfessionalService result = useCase.assignService(
                tenantId,
                professional.id(),
                spaService.id(),
                null,
                null
        );

        assertEquals(
                spaService.id(),
                result.serviceId()
        );

        assertNull(result.customPrice());

        assertNull(result.customDurationMinutes());

        verify(associations).save(result);
    }

    @Test
    void shouldAssignServiceWithConfiguredBuffers() {

        SpaService spaService = createSpaService(10, 15);

        mockActiveProfessional();
        mockExistingService(spaService);
        mockAssociationSave();

        ProfessionalService result = useCase.assignService(
                tenantId,
                professional.id(),
                spaService.id(),
                CUSTOM_PRICE,
                75
        );

        assertEquals(
                spaService.id(),
                result.serviceId()
        );

        assertEquals(
                CUSTOM_PRICE,
                result.customPrice()
        );

        assertEquals(
                75,
                result.customDurationMinutes()
        );

        assertEquals(
                10,
                spaService.bufferBeforeMinutes()
        );

        assertEquals(
                15,
                spaService.bufferAfterMinutes()
        );

        assertEquals(
                60,
                spaService.durationMinutes()
        );

        verify(associations).save(result);

        verify(services, never()).save(any());
    }

    @Test
    void shouldRejectServiceFromAnotherTenant() {

        UUID anotherTenantId = UUID.randomUUID();

        ServiceCategory anotherCategory =
                ServiceCategory.create(
                        anotherTenantId,
                        "Tratamentos",
                        null
                );

        SpaService anotherService = SpaService.create(
                anotherTenantId,
                anotherCategory.id(),
                "Massagem Terapêutica",
                null,
                60,
                10,
                15,
                SERVICE_PRICE
        );

        mockActiveProfessional();

        when(services.findByIdAndTenantId(
                anotherService.id(),
                tenantId
        )).thenReturn(Optional.empty());

        assertThrows(
                ProfessionalDomainException.class,
                () -> useCase.assignService(
                        tenantId,
                        professional.id(),
                        anotherService.id(),
                        null,
                        null
                )
        );

        verify(services).findByIdAndTenantId(
                anotherService.id(),
                tenantId
        );

        verify(associations, never()).save(any());
    }

    @Test
    void shouldRejectServiceForInactiveProfessional() {

        Professional inactive = professional.changeStatus(
                ProfessionalStatus.INACTIVE
        );

        when(professionals.findByIdAndTenantId(
                professional.id(),
                tenantId
        )).thenReturn(Optional.of(inactive));

        assertThrows(
                ProfessionalDomainException.class,
                () -> useCase.assignService(
                        tenantId,
                        professional.id(),
                        UUID.randomUUID(),
                        null,
                        null
                )
        );

        verifyNoInteractions(services);

        verify(associations, never()).save(any());
    }

    // =========================================================
    // MÉTODOS AUXILIARES
    // =========================================================

    private SpaService createSpaService(
            int bufferBefore,
            int bufferAfter
    ) {

        return SpaService.create(
                tenantId,
                category.id(),
                "Massagem Relaxante",
                "Tratamento corporal",
                60,
                bufferBefore,
                bufferAfter,
                SERVICE_PRICE
        );
    }

    private void mockActiveProfessional() {

        when(professionals.findByIdAndTenantId(
                professional.id(),
                tenantId
        )).thenReturn(Optional.of(professional));
    }

    private void mockExistingService(SpaService spaService) {

        when(services.findByIdAndTenantId(
                spaService.id(),
                tenantId
        )).thenReturn(Optional.of(spaService));
    }

    private void mockAssociationSave() {

        when(associations.save(any(ProfessionalService.class)))
                .thenAnswer(invocation ->
                        invocation.getArgument(0)
                );
    }
}
