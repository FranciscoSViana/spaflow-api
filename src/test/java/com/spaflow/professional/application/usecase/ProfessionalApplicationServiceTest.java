package com.spaflow.professional.application.usecase;

import com.spaflow.professional.application.exception.ProfessionalNotFoundException;
import com.spaflow.professional.application.port.out.ProfessionalRepositoryPort;
import com.spaflow.professional.application.port.out.ProfessionalServiceRepositoryPort;
import com.spaflow.professional.domain.exception.ProfessionalDomainException;
import com.spaflow.professional.domain.model.Professional;
import com.spaflow.professional.domain.model.ProfessionalService;
import com.spaflow.professional.domain.model.ProfessionalStatus;
import com.spaflow.service.application.port.out.SpaServiceRepositoryPort;
import com.spaflow.service.domain.model.SpaService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ProfessionalApplicationServiceTest {

    private ProfessionalRepositoryPort professionals;
    private ProfessionalServiceRepositoryPort associations;
    private SpaServiceRepositoryPort services;
    private ProfessionalApplicationService useCase;

    private UUID tenantId;
    private Professional professional;

    @BeforeEach
    void setup() {
        professionals = mock(ProfessionalRepositoryPort.class);
        associations = mock(ProfessionalServiceRepositoryPort.class);
        services = mock(SpaServiceRepositoryPort.class);

        useCase = new ProfessionalApplicationService(
                professionals, associations, services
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

    @Test
    void shouldCreateProfessional() {
        when(professionals.save(any(Professional.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        Professional result = useCase.create(
                tenantId,
                "Ana Oliveira",
                "ana@spaflow.test",
                null,
                null
        );

        assertEquals(tenantId, result.tenantId());
        assertEquals(ProfessionalStatus.ACTIVE, result.status());
        assertTrue(result.canReceiveAppointments());
    }

    @Test
    void shouldNotAccessAnotherTenantProfessional() {
        when(professionals.findByIdAndTenantId(
                professional.id(), UUID.randomUUID()
        )).thenReturn(Optional.empty());

        assertThrows(
                ProfessionalNotFoundException.class,
                () -> useCase.get(
                        UUID.randomUUID(), professional.id()
                )
        );
    }

    @Test
    void shouldDeactivateProfessional() {
        when(professionals.findByIdAndTenantId(
                professional.id(), tenantId
        )).thenReturn(Optional.of(professional));

        when(professionals.save(any(Professional.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        Professional result = useCase.changeStatus(
                tenantId,
                professional.id(),
                ProfessionalStatus.INACTIVE
        );

        assertEquals(ProfessionalStatus.INACTIVE, result.status());
        assertFalse(result.canReceiveAppointments());
    }

    @Test
    void shouldAssignService() {
        UUID serviceId = UUID.randomUUID();

        SpaService spaService = SpaService.create(
                tenantId,
                UUID.randomUUID(),
                "Massagem Relaxante",
                null,
                60,
                new BigDecimal("180.00")
        );

        when(professionals.findByIdAndTenantId(
                professional.id(), tenantId
        )).thenReturn(Optional.of(professional));

        when(services.findByIdAndTenantId(
                serviceId, tenantId
        )).thenReturn(Optional.of(spaService));

        when(associations.save(any(ProfessionalService.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        ProfessionalService result = useCase.assignService(
                tenantId,
                professional.id(),
                serviceId,
                new BigDecimal("220.00"),
                75
        );

        assertEquals(serviceId, result.serviceId());
        assertEquals(
                new BigDecimal("220.00"),
                result.customPrice()
        );
        assertEquals(75, result.customDurationMinutes());
    }

    @Test
    void shouldRejectServiceFromAnotherTenant() {
        UUID serviceId = UUID.randomUUID();

        when(professionals.findByIdAndTenantId(
                professional.id(), tenantId
        )).thenReturn(Optional.of(professional));

        assertThrows(
                ProfessionalDomainException.class,
                () -> useCase.assignService(
                        tenantId,
                        professional.id(),
                        serviceId,
                        null,
                        null
                )
        );

        verify(associations, never()).save(any());
    }

    @Test
    void shouldRejectServiceForInactiveProfessional() {
        Professional inactive = professional.changeStatus(
                ProfessionalStatus.INACTIVE
        );

        when(professionals.findByIdAndTenantId(
                professional.id(), tenantId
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
    }
}
