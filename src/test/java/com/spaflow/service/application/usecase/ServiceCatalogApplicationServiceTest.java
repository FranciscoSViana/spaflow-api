package com.spaflow.service.application.usecase;

import com.spaflow.service.application.exception.ServiceAlreadyExistsException;
import com.spaflow.service.application.exception.ServiceCategoryNotFoundException;
import com.spaflow.service.application.exception.ServiceNotFoundException;
import com.spaflow.service.application.port.out.ServiceCategoryRepositoryPort;
import com.spaflow.service.application.port.out.SpaServiceRepositoryPort;
import com.spaflow.service.domain.exception.ServiceDomainException;
import com.spaflow.service.domain.model.ServiceCategory;
import com.spaflow.service.domain.model.ServiceStatus;
import com.spaflow.service.domain.model.SpaService;
import com.spaflow.shared.application.port.out.ScheduleLockPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ServiceCatalogApplicationServiceTest {

    private static final BigDecimal PRICE = new BigDecimal("180.00");

    private ServiceCategoryRepositoryPort categories;
    private SpaServiceRepositoryPort services;
    private ServiceCatalogApplicationService useCase;

    private UUID tenantId;
    private ServiceCategory category;

    private ScheduleLockPort scheduleLock;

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
                "Procedimentos corporais"
        );

        when(categories.findByIdAndTenantId(
                category.id(),
                tenantId
        )).thenReturn(Optional.of(category));
    }

    // =========================================================
    // CATEGORIAS
    // =========================================================

    @Test
    void shouldCreateCategory() {

        when(categories.save(any(ServiceCategory.class)))
                .thenAnswer(invocation ->
                        invocation.getArgument(0)
                );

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
    void shouldRejectCategoryFromAnotherTenant() {

        UUID anotherCategoryId = UUID.randomUUID();

        when(categories.findByIdAndTenantId(
                anotherCategoryId,
                tenantId
        )).thenReturn(Optional.empty());

        assertThrows(
                ServiceCategoryNotFoundException.class,
                () -> useCase.createService(
                        tenantId,
                        anotherCategoryId,
                        "Massagem Relaxante",
                        null,
                        60,
                        null,
                        null,
                        PRICE
                )
        );

        verify(categories).findByIdAndTenantId(
                anotherCategoryId,
                tenantId
        );

        verify(services, never()).save(any());
    }

    // =========================================================
    // CRIAÇÃO DE SERVIÇOS
    // =========================================================

    @Test
    void shouldCreateService() {

        mockServiceSave();

        SpaService result = useCase.createService(
                tenantId,
                category.id(),
                "Massagem Relaxante",
                null,
                60,
                null,
                null,
                PRICE
        );

        assertEquals(tenantId, result.tenantId());
        assertEquals(category.id(), result.categoryId());
        assertEquals(60, result.durationMinutes());
        assertEquals(PRICE, result.price());
        assertEquals(ServiceStatus.ACTIVE, result.status());

        assertEquals(0, result.bufferBeforeMinutes());
        assertEquals(0, result.bufferAfterMinutes());
        assertEquals(60, result.totalOccupiedMinutes());

        verify(services).save(result);
    }

    @Test
    void shouldCreateServiceWithExplicitBuffers() {

        mockServiceSave();

        SpaService result = useCase.createService(
                tenantId,
                category.id(),
                "Massagem Relaxante",
                null,
                60,
                10,
                15,
                PRICE
        );

        assertEquals(10, result.bufferBeforeMinutes());
        assertEquals(15, result.bufferAfterMinutes());
        assertEquals(85, result.totalOccupiedMinutes());
        assertEquals(60, result.durationMinutes());
        assertEquals(PRICE, result.price());

        verify(services).save(result);
    }

    @Test
    void shouldDefaultOnlyMissingBufferBeforeToZero() {

        mockServiceSave();

        SpaService result = useCase.createService(
                tenantId,
                category.id(),
                "Massagem Relaxante",
                null,
                60,
                null,
                15,
                PRICE
        );

        assertEquals(0, result.bufferBeforeMinutes());
        assertEquals(15, result.bufferAfterMinutes());
        assertEquals(75, result.totalOccupiedMinutes());

        verify(services).save(result);
    }

    @Test
    void shouldDefaultOnlyMissingBufferAfterToZero() {

        mockServiceSave();

        SpaService result = useCase.createService(
                tenantId,
                category.id(),
                "Massagem Relaxante",
                null,
                60,
                10,
                null,
                PRICE
        );

        assertEquals(10, result.bufferBeforeMinutes());
        assertEquals(0, result.bufferAfterMinutes());
        assertEquals(70, result.totalOccupiedMinutes());

        verify(services).save(result);
    }

    @ParameterizedTest
    @CsvSource({
            "-1, 15",
            "241, 15",
            "10, -1",
            "10, 241"
    })
    void shouldRejectInvalidBuffersDuringCreation(
            int bufferBefore,
            int bufferAfter
    ) {

        assertThrows(
                ServiceDomainException.class,
                () -> useCase.createService(
                        tenantId,
                        category.id(),
                        "Massagem Relaxante",
                        null,
                        60,
                        bufferBefore,
                        bufferAfter,
                        PRICE
                )
        );

        verify(services, never()).save(any());
    }

    @Test
    void shouldRejectDuplicateServiceName() {

        when(services.existsByTenantIdAndNameIgnoreCase(
                tenantId,
                "Massagem"
        )).thenReturn(true);

        assertThrows(
                ServiceAlreadyExistsException.class,
                () -> useCase.createService(
                        tenantId,
                        category.id(),
                        "Massagem",
                        null,
                        60,
                        10,
                        15,
                        new BigDecimal("100.00")
                )
        );

        verify(services, never()).save(any());
    }

    // =========================================================
    // CONSULTA DE SERVIÇOS
    // =========================================================

    @Test
    void shouldNotReadServiceFromAnotherTenant() {

        UUID serviceId = UUID.randomUUID();

        when(services.findByIdAndTenantId(
                serviceId,
                tenantId
        )).thenReturn(Optional.empty());

        assertThrows(
                ServiceNotFoundException.class,
                () -> useCase.getService(
                        tenantId,
                        serviceId
                )
        );

        verify(services).findByIdAndTenantId(
                serviceId,
                tenantId
        );
    }

    // =========================================================
    // ATUALIZAÇÃO DE SERVIÇOS
    // =========================================================

    @Test
    void shouldUpdateServiceBuffers() {

        SpaService current = existingService(10, 15);

        mockExistingService(current);
        mockServiceSave();

        SpaService result = updateService(
                current,
                20,
                30
        );

        assertEquals(current.id(), result.id());
        assertEquals(current.tenantId(), result.tenantId());
        assertEquals(current.createdAt(), result.createdAt());

        assertEquals(20, result.bufferBeforeMinutes());
        assertEquals(30, result.bufferAfterMinutes());
        assertEquals(110, result.totalOccupiedMinutes());

        assertEquals(10, current.bufferBeforeMinutes());
        assertEquals(15, current.bufferAfterMinutes());

        verify(services).save(result);
    }

    @Test
    void shouldPreserveBuffersWhenOmittedDuringUpdate() {

        SpaService current = existingService(10, 15);

        mockExistingService(current);
        mockServiceSave();

        SpaService result = updateService(
                current,
                null,
                null
        );

        assertEquals(10, result.bufferBeforeMinutes());
        assertEquals(15, result.bufferAfterMinutes());
        assertEquals(85, result.totalOccupiedMinutes());

        verify(services).save(result);
    }

    @Test
    void shouldPreserveBufferBeforeWhenOnlyAfterIsUpdated() {

        SpaService current = existingService(10, 15);

        mockExistingService(current);
        mockServiceSave();

        SpaService result = updateService(
                current,
                null,
                30
        );

        assertEquals(10, result.bufferBeforeMinutes());
        assertEquals(30, result.bufferAfterMinutes());
        assertEquals(100, result.totalOccupiedMinutes());

        verify(services).save(result);
    }

    @Test
    void shouldPreserveBufferAfterWhenOnlyBeforeIsUpdated() {

        SpaService current = existingService(10, 15);

        mockExistingService(current);
        mockServiceSave();

        SpaService result = updateService(
                current,
                20,
                null
        );

        assertEquals(20, result.bufferBeforeMinutes());
        assertEquals(15, result.bufferAfterMinutes());
        assertEquals(95, result.totalOccupiedMinutes());

        verify(services).save(result);
    }

    @Test
    void shouldRemoveBuffersWhenExplicitlyUpdatedToZero() {

        SpaService current = existingService(10, 15);

        mockExistingService(current);
        mockServiceSave();

        SpaService result = updateService(
                current,
                0,
                0
        );

        assertEquals(0, result.bufferBeforeMinutes());
        assertEquals(0, result.bufferAfterMinutes());
        assertEquals(60, result.totalOccupiedMinutes());

        verify(services).save(result);
    }

    @ParameterizedTest
    @CsvSource({
            "-1, 15",
            "241, 15",
            "10, -1",
            "10, 241"
    })
    void shouldRejectInvalidBuffersDuringUpdate(
            int bufferBefore,
            int bufferAfter
    ) {

        SpaService current = existingService(10, 15);

        mockExistingService(current);

        assertThrows(
                ServiceDomainException.class,
                () -> updateService(
                        current,
                        bufferBefore,
                        bufferAfter
                )
        );

        verify(services, never()).save(any());
    }

    @Test
    void shouldRejectUpdateFromAnotherTenant() {

        UUID anotherServiceId = UUID.randomUUID();

        when(services.findByIdAndTenantId(
                anotherServiceId,
                tenantId
        )).thenReturn(Optional.empty());

        assertThrows(
                ServiceNotFoundException.class,
                () -> useCase.updateService(
                        tenantId,
                        anotherServiceId,
                        category.id(),
                        "Massagem Relaxante",
                        null,
                        60,
                        10,
                        15,
                        PRICE
                )
        );

        verify(services, never()).save(any());
    }

    @Test
    void shouldRejectDuplicateServiceNameDuringUpdate() {

        SpaService current = existingService(10, 15);

        mockExistingService(current);

        when(services.existsByTenantIdAndNameIgnoreCaseAndIdNot(
                tenantId,
                current.name(),
                current.id()
        )).thenReturn(true);

        assertThrows(
                ServiceAlreadyExistsException.class,
                () -> updateService(
                        current,
                        20,
                        30
                )
        );

        verify(services, never()).save(any());
    }

    // =========================================================
    // ALTERAÇÃO DE STATUS
    // =========================================================

    @Test
    void shouldDeactivateService() {

        SpaService current = existingService(10, 15);

        mockExistingService(current);
        mockServiceSave();

        SpaService result = useCase.changeStatus(
                tenantId,
                current.id(),
                ServiceStatus.INACTIVE
        );

        assertEquals(ServiceStatus.INACTIVE, result.status());
        assertEquals(current.id(), result.id());
        assertEquals(current.tenantId(), result.tenantId());

        assertEquals(10, result.bufferBeforeMinutes());
        assertEquals(15, result.bufferAfterMinutes());
        assertEquals(85, result.totalOccupiedMinutes());

        verify(services).save(result);
    }

    @Test
    void shouldRejectNullStatus() {

        SpaService current = existingService(10, 15);

        mockExistingService(current);

        assertThrows(
                ServiceDomainException.class,
                () -> useCase.changeStatus(
                        tenantId,
                        current.id(),
                        null
                )
        );

        verify(services, never()).save(any());
    }

    // =========================================================
    // MÉTODOS AUXILIARES
    // =========================================================

    private SpaService existingService(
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
                PRICE
        );
    }

    private void mockExistingService(SpaService service) {

        when(services.findByIdAndTenantId(
                service.id(),
                tenantId
        )).thenReturn(Optional.of(service));
    }

    private void mockServiceSave() {

        when(services.save(any(SpaService.class)))
                .thenAnswer(invocation ->
                        invocation.getArgument(0)
                );
    }

    private SpaService updateService(
            SpaService current,
            Integer bufferBefore,
            Integer bufferAfter
    ) {

        return useCase.updateService(
                tenantId,
                current.id(),
                current.categoryId(),
                current.name(),
                current.description(),
                current.durationMinutes(),
                bufferBefore,
                bufferAfter,
                current.price()
        );
    }
}
