package com.spaflow.service.domain.model;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class SpaServiceVisibilityTest {

    private SpaService service;

    @BeforeEach
    void setUp() {

        service = SpaService.create(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "Massagem Relaxante",
                "Tratamento corporal",
                60,
                10,
                15,
                new BigDecimal("180.00")
        );
    }

    @Test
    void shouldCreateServiceWithoutPublicVisibility() {

        assertFalse(service.publicVisible());

        assertFalse(service.isPubliclyAvailable());

        assertEquals(
                ServiceStatus.ACTIVE,
                service.status()
        );
    }

    @Test
    void shouldPublishServiceWithoutChangingCommercialData() {

        SpaService published =
                service.changeVisibility(true);

        assertTrue(published.publicVisible());

        assertTrue(published.isPubliclyAvailable());

        assertEquals(service.id(), published.id());

        assertEquals(
                service.tenantId(),
                published.tenantId()
        );

        assertEquals(
                service.categoryId(),
                published.categoryId()
        );

        assertEquals(service.price(), published.price());

        assertEquals(
                service.durationMinutes(),
                published.durationMinutes()
        );

        assertEquals(
                service.bufferBeforeMinutes(),
                published.bufferBeforeMinutes()
        );

        assertEquals(
                service.bufferAfterMinutes(),
                published.bufferAfterMinutes()
        );

        assertEquals(
                service.createdAt(),
                published.createdAt()
        );

        assertFalse(service.publicVisible());
    }

    @Test
    void shouldUnpublishServiceWithoutChangingStatus() {

        SpaService unpublished = service
                .changeVisibility(true)
                .changeVisibility(false);

        assertFalse(unpublished.publicVisible());

        assertFalse(unpublished.isPubliclyAvailable());

        assertEquals(
                ServiceStatus.ACTIVE,
                unpublished.status()
        );
    }

    @Test
    void shouldKeepSameInstanceWhenVisibilityDoesNotChange() {

        assertSame(
                service,
                service.changeVisibility(false)
        );

        SpaService published =
                service.changeVisibility(true);

        assertSame(
                published,
                published.changeVisibility(true)
        );
    }

    @Test
    void shouldPreserveVisibilityWhenUpdatingService() {

        SpaService published =
                service.changeVisibility(true);

        SpaService updated = published.update(
                published.categoryId(),
                "Massagem Terapêutica",
                "Descrição atualizada",
                90,
                15,
                20,
                new BigDecimal("250.00")
        );

        assertTrue(updated.publicVisible());

        assertTrue(updated.isPubliclyAvailable());

        assertEquals(90, updated.durationMinutes());

        assertEquals(15, updated.bufferBeforeMinutes());

        assertEquals(20, updated.bufferAfterMinutes());

        assertEquals(
                new BigDecimal("250.00"),
                updated.price()
        );

        assertEquals(125, updated.totalOccupiedMinutes());
    }

    @Test
    void shouldHideInactiveServiceEvenWhenPublished() {

        SpaService inactive = service
                .changeVisibility(true)
                .changeStatus(ServiceStatus.INACTIVE);

        assertTrue(inactive.publicVisible());

        assertFalse(inactive.isPubliclyAvailable());
    }

    @Test
    void shouldRestorePublicEligibilityWhenReactivated() {

        SpaService reactivated = service
                .changeVisibility(true)
                .changeStatus(ServiceStatus.INACTIVE)
                .changeStatus(ServiceStatus.ACTIVE);

        assertTrue(reactivated.publicVisible());

        assertTrue(reactivated.isPubliclyAvailable());
    }

    @Test
    void shouldKeepUnpublishedServiceHiddenWhenReactivated() {

        SpaService reactivated = service
                .changeStatus(ServiceStatus.INACTIVE)
                .changeStatus(ServiceStatus.ACTIVE);

        assertFalse(reactivated.publicVisible());

        assertFalse(reactivated.isPubliclyAvailable());
    }
}
