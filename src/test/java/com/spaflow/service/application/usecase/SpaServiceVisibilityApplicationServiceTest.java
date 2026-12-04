package com.spaflow.service.application.usecase;

import com.spaflow.service.application.exception.ServiceNotFoundException;
import com.spaflow.service.application.port.out.ServiceCategoryRepositoryPort;
import com.spaflow.service.application.port.out.SpaServiceRepositoryPort;
import com.spaflow.service.domain.model.ServiceCategory;
import com.spaflow.service.domain.model.ServiceStatus;
import com.spaflow.service.domain.model.SpaService;
import com.spaflow.shared.application.port.out.ScheduleLockPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class SpaServiceVisibilityApplicationServiceTest {

    private static final BigDecimal PRICE =
            new BigDecimal("180.00");

    private ServiceCategoryRepositoryPort categories;

    private SpaServiceRepositoryPort services;

    private ScheduleLockPort scheduleLock;

    private ServiceCatalogApplicationService useCase;

    private UUID tenantId;

    private ServiceCategory category;

    private SpaService service;

    @BeforeEach
    void setup() {

        categories = mock(
                ServiceCategoryRepositoryPort.class
        );

        services = mock(
                SpaServiceRepositoryPort.class
        );

        scheduleLock = mock(
                ScheduleLockPort.class
        );

        useCase = new ServiceCatalogApplicationService(
                categories,
                services,
                scheduleLock
        );

        tenantId = UUID.randomUUID();

        category = ServiceCategory.create(
                tenantId,
                "Massagens",
                "Tratamentos corporais"
        );

        service = SpaService.create(
                tenantId,
                category.id(),
                "Massagem Relaxante",
                "Tratamento de relaxamento",
                60,
                10,
                15,
                PRICE
        );
    }

    // =========================================================
    // VIS-APP-01 - PUBLICAÇÃO
    // =========================================================

    @Test
    void shouldPublishService() {

        mockExistingService(service);
        mockSave();

        SpaService result = useCase.changeVisibility(
                tenantId,
                service.id(),
                true
        );

        assertFalse(service.publicVisible());

        assertTrue(result.publicVisible());

        assertTrue(result.isPubliclyAvailable());

        assertEquals(
                ServiceStatus.ACTIVE,
                result.status()
        );

        verify(scheduleLock).acquire(tenantId);

        verify(services).save(result);
    }

    // =========================================================
    // VIS-APP-02 - DESPUBLICAÇÃO
    // =========================================================

    @Test
    void shouldUnpublishService() {

        SpaService published =
                service.changeVisibility(true);

        mockExistingService(published);
        mockSave();

        SpaService result = useCase.changeVisibility(
                tenantId,
                published.id(),
                false
        );

        assertFalse(result.publicVisible());

        assertFalse(result.isPubliclyAvailable());

        assertEquals(
                ServiceStatus.ACTIVE,
                result.status()
        );

        verify(scheduleLock).acquire(tenantId);

        verify(services).save(result);
    }

    // =========================================================
    // VIS-APP-03 - PUBLICAÇÃO IDEMPOTENTE
    // =========================================================

    @Test
    void shouldNotPersistAlreadyPublishedService() {

        SpaService published =
                service.changeVisibility(true);

        mockExistingService(published);

        SpaService result = useCase.changeVisibility(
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

        verify(services, never()).save(any());
    }

    // =========================================================
    // VIS-APP-04 - DESPUBLICAÇÃO IDEMPOTENTE
    // =========================================================

    @Test
    void shouldNotPersistAlreadyUnpublishedService() {

        mockExistingService(service);

        SpaService result = useCase.changeVisibility(
                tenantId,
                service.id(),
                false
        );

        assertSame(service, result);

        assertEquals(
                service.updatedAt(),
                result.updatedAt()
        );

        verify(scheduleLock).acquire(tenantId);

        verify(services, never()).save(any());
    }

    // =========================================================
    // VIS-APP-05 - SERVIÇO INEXISTENTE
    // =========================================================

    @Test
    void shouldRejectNonexistentService() {

        UUID nonexistentId = UUID.randomUUID();

        when(services.findByIdAndTenantId(
                nonexistentId,
                tenantId
        )).thenReturn(Optional.empty());

        assertThrows(
                ServiceNotFoundException.class,
                () -> useCase.changeVisibility(
                        tenantId,
                        nonexistentId,
                        true
                )
        );

        verify(scheduleLock).acquire(tenantId);

        verify(services).findByIdAndTenantId(
                nonexistentId,
                tenantId
        );

        verify(services, never()).save(any());
    }

    // =========================================================
    // VIS-APP-06 - ISOLAMENTO ENTRE TENANTS
    // =========================================================

    @Test
    void shouldRejectVisibilityChangeFromAnotherTenant() {

        UUID anotherTenantId = UUID.randomUUID();

        when(services.findByIdAndTenantId(
                service.id(),
                anotherTenantId
        )).thenReturn(Optional.empty());

        assertThrows(
                ServiceNotFoundException.class,
                () -> useCase.changeVisibility(
                        anotherTenantId,
                        service.id(),
                        true
                )
        );

        verify(scheduleLock).acquire(anotherTenantId);

        verify(services).findByIdAndTenantId(
                service.id(),
                anotherTenantId
        );

        verify(services, never()).findByIdAndTenantId(
                service.id(),
                tenantId
        );

        verify(services, never()).save(any());
    }

    // =========================================================
    // VIS-APP-07 - ORDEM DE AQUISIÇÃO DO LOCK
    // =========================================================

    @Test
    void shouldAcquireLockBeforeReadingAndSaving() {

        mockExistingService(service);
        mockSave();

        SpaService result = useCase.changeVisibility(
                tenantId,
                service.id(),
                true
        );

        InOrder order = inOrder(
                scheduleLock,
                services
        );

        order.verify(scheduleLock).acquire(tenantId);

        order.verify(services).findByIdAndTenantId(
                service.id(),
                tenantId
        );

        order.verify(services).save(result);

        order.verifyNoMoreInteractions();

        verifyNoInteractions(categories);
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
                        service.id(),
                        true
                )
        );

        assertSame(failure, result);

        verify(scheduleLock).acquire(tenantId);

        verifyNoInteractions(
                categories,
                services
        );
    }

    // =========================================================
    // VIS-APP-09 - PRESERVAÇÃO DOS ATRIBUTOS
    // =========================================================

    @Test
    void shouldPreserveServiceDataWhenPublishing() {

        mockExistingService(service);
        mockSave();

        SpaService result = useCase.changeVisibility(
                tenantId,
                service.id(),
                true
        );

        assertAll(
                () -> assertEquals(
                        service.id(),
                        result.id()
                ),
                () -> assertEquals(
                        service.tenantId(),
                        result.tenantId()
                ),
                () -> assertEquals(
                        service.categoryId(),
                        result.categoryId()
                ),
                () -> assertEquals(
                        service.name(),
                        result.name()
                ),
                () -> assertEquals(
                        service.description(),
                        result.description()
                ),
                () -> assertEquals(
                        service.durationMinutes(),
                        result.durationMinutes()
                ),
                () -> assertEquals(
                        service.bufferBeforeMinutes(),
                        result.bufferBeforeMinutes()
                ),
                () -> assertEquals(
                        service.bufferAfterMinutes(),
                        result.bufferAfterMinutes()
                ),
                () -> assertEquals(
                        service.totalOccupiedMinutes(),
                        result.totalOccupiedMinutes()
                ),
                () -> assertEquals(
                        85,
                        result.totalOccupiedMinutes()
                ),
                () -> assertEquals(
                        service.price(),
                        result.price()
                ),
                () -> assertEquals(
                        service.status(),
                        result.status()
                ),
                () -> assertEquals(
                        service.createdAt(),
                        result.createdAt()
                ),
                () -> assertTrue(
                        result.publicVisible()
                )
        );

        verify(services).save(result);

        verifyNoInteractions(categories);
    }

    // =========================================================
    // VIS-APP-10 - SERVIÇO INATIVO
    // =========================================================

    @Test
    void shouldNotMakeInactiveServicePubliclyAvailable() {

        SpaService inactive =
                service.changeStatus(
                        ServiceStatus.INACTIVE
                );

        mockExistingService(inactive);
        mockSave();

        SpaService result = useCase.changeVisibility(
                tenantId,
                inactive.id(),
                true
        );

        assertTrue(result.publicVisible());

        assertFalse(result.isPubliclyAvailable());

        assertEquals(
                ServiceStatus.INACTIVE,
                result.status()
        );

        verify(services).save(result);
    }

    // =========================================================
    // MÉTODOS AUXILIARES
    // =========================================================

    private void mockExistingService(
            SpaService current
    ) {

        when(services.findByIdAndTenantId(
                current.id(),
                current.tenantId()
        )).thenReturn(Optional.of(current));
    }

    private void mockSave() {

        when(services.save(any(SpaService.class)))
                .thenAnswer(invocation ->
                        invocation.getArgument(0)
                );
    }
}
