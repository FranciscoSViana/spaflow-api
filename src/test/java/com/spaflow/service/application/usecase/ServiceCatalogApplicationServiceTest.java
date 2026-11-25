package com.spaflow.service.application.usecase;

import com.spaflow.service.application.exception.ServiceAlreadyExistsException;
import com.spaflow.service.application.exception.ServiceCategoryNotFoundException;
import com.spaflow.service.application.exception.ServiceNotFoundException;
import com.spaflow.service.application.port.out.ServiceCategoryRepositoryPort;
import com.spaflow.service.application.port.out.SpaServiceRepositoryPort;
import com.spaflow.service.domain.model.ServiceCategory;
import com.spaflow.service.domain.model.ServiceStatus;
import com.spaflow.service.domain.model.SpaService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ServiceCatalogApplicationServiceTest {

    private ServiceCategoryRepositoryPort categories;
    private SpaServiceRepositoryPort services;
    private ServiceCatalogApplicationService useCase;

    private UUID tenantId;
    private ServiceCategory category;

    @BeforeEach
    void setup() {
        categories = mock(ServiceCategoryRepositoryPort.class);
        services = mock(SpaServiceRepositoryPort.class);

        useCase = new ServiceCatalogApplicationService(
                categories, services
        );

        tenantId = UUID.randomUUID();

        category = ServiceCategory.create(
                tenantId,
                "Massagens",
                "Procedimentos corporais"
        );

        when(categories.findByIdAndTenantId(
                category.id(), tenantId
        )).thenReturn(Optional.of(category));
    }

    @Test
    void shouldCreateCategory() {
        when(categories.save(any(ServiceCategory.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        ServiceCategory result = useCase.createCategory(
                tenantId,
                "Massagens",
                "Relaxamento"
        );

        assertEquals(tenantId, result.tenantId());
        assertEquals("Massagens", result.name());
        assertTrue(result.active());

        verify(categories).save(any(ServiceCategory.class));
    }

    @Test
    void shouldCreateService() {
        when(services.save(any(SpaService.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        SpaService result = useCase.createService(
                tenantId,
                category.id(),
                "Massagem Relaxante",
                "Sessão de relaxamento",
                60,
                new BigDecimal("180.00")
        );

        assertEquals(tenantId, result.tenantId());
        assertEquals(category.id(), result.categoryId());
        assertEquals(60, result.durationMinutes());
        assertEquals(new BigDecimal("180.00"), result.price());
        assertEquals(ServiceStatus.ACTIVE, result.status());
    }

    @Test
    void shouldRejectCategoryFromAnotherTenant() {
        UUID anotherCategoryId = UUID.randomUUID();

        assertThrows(
                ServiceCategoryNotFoundException.class,
                () -> useCase.createService(
                        tenantId,
                        anotherCategoryId,
                        "Massagem",
                        null,
                        60,
                        new BigDecimal("100.00")
                )
        );

        verify(services, never()).save(any());
    }

    @Test
    void shouldRejectDuplicateServiceName() {
        when(services.existsByTenantIdAndNameIgnoreCase(
                tenantId, "Massagem"
        )).thenReturn(true);

        assertThrows(
                ServiceAlreadyExistsException.class,
                () -> useCase.createService(
                        tenantId,
                        category.id(),
                        "Massagem",
                        null,
                        60,
                        new BigDecimal("100.00")
                )
        );
    }

    @Test
    void shouldNotReadServiceFromAnotherTenant() {
        UUID serviceId = UUID.randomUUID();

        assertThrows(
                ServiceNotFoundException.class,
                () -> useCase.getService(tenantId, serviceId)
        );
    }

    @Test
    void shouldDeactivateService() {
        SpaService current = SpaService.create(
                tenantId,
                category.id(),
                "Massagem",
                null,
                60,
                new BigDecimal("150.00")
        );

        when(services.findByIdAndTenantId(
                current.id(), tenantId
        )).thenReturn(Optional.of(current));

        when(services.save(any(SpaService.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        SpaService result = useCase.changeStatus(
                tenantId,
                current.id(),
                ServiceStatus.INACTIVE
        );

        assertEquals(ServiceStatus.INACTIVE, result.status());
        assertEquals(current.id(), result.id());
        assertEquals(current.tenantId(), result.tenantId());
    }
}
