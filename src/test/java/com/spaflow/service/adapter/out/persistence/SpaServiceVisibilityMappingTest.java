package com.spaflow.service.adapter.out.persistence;

import com.spaflow.service.domain.model.ServiceStatus;
import com.spaflow.service.domain.model.SpaService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class SpaServiceVisibilityMappingTest {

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
    void shouldMapUnpublishedService() {

        SpaServiceJpaEntity entity =
                new SpaServiceJpaEntity(service);

        SpaService restored = entity.toDomain();

        assertFalse(restored.publicVisible());

        assertEquals(service, restored);
    }

    @Test
    void shouldMapPublishedService() {

        SpaService published =
                service.changeVisibility(true);

        SpaServiceJpaEntity entity =
                new SpaServiceJpaEntity(published);

        SpaService restored = entity.toDomain();

        assertTrue(restored.publicVisible());

        assertEquals(published, restored);
    }

    @Test
    void shouldUpdateVisibilityFromFalseToTrue() {

        SpaServiceJpaEntity entity =
                new SpaServiceJpaEntity(service);

        SpaService published =
                service.changeVisibility(true);

        entity.update(published);

        assertTrue(entity.toDomain().publicVisible());

        assertEquals(published, entity.toDomain());
    }

    @Test
    void shouldUpdateVisibilityFromTrueToFalse() {

        SpaService published =
                service.changeVisibility(true);

        SpaServiceJpaEntity entity =
                new SpaServiceJpaEntity(published);

        SpaService unpublished =
                published.changeVisibility(false);

        entity.update(unpublished);

        assertFalse(entity.toDomain().publicVisible());

        assertEquals(unpublished, entity.toDomain());
    }

    @Test
    void shouldPreserveVisibilityDuringCommercialUpdate() {

        SpaService published =
                service.changeVisibility(true);

        SpaServiceJpaEntity entity =
                new SpaServiceJpaEntity(published);

        SpaService updated = entity.toDomain().update(
                service.categoryId(),
                "Massagem Terapêutica",
                "Descrição atualizada",
                90,
                15,
                20,
                new BigDecimal("250.00")
        );

        entity.update(updated);

        SpaService restored = entity.toDomain();

        assertTrue(restored.publicVisible());

        assertEquals(90, restored.durationMinutes());

        assertEquals(15, restored.bufferBeforeMinutes());

        assertEquals(20, restored.bufferAfterMinutes());

        assertEquals(125, restored.totalOccupiedMinutes());

        assertEquals(
                new BigDecimal("250.00"),
                restored.price()
        );

        assertEquals(updated, restored);
    }

    @Test
    void shouldPreserveVisibilityDuringStatusUpdate() {

        SpaService published =
                service.changeVisibility(true);

        SpaServiceJpaEntity entity =
                new SpaServiceJpaEntity(published);

        SpaService inactive = entity.toDomain()
                .changeStatus(ServiceStatus.INACTIVE);

        entity.update(inactive);

        SpaService restored = entity.toDomain();

        assertTrue(restored.publicVisible());

        assertFalse(restored.isPubliclyAvailable());

        assertEquals(
                ServiceStatus.INACTIVE,
                restored.status()
        );
    }

    @Test
    void shouldPreserveCommercialDataDuringVisibilityUpdate() {

        SpaServiceJpaEntity entity =
                new SpaServiceJpaEntity(service);

        entity.update(
                entity.toDomain().changeVisibility(true)
        );

        SpaService restored = entity.toDomain();

        assertEquals(service.price(), restored.price());

        assertEquals(
                service.durationMinutes(),
                restored.durationMinutes()
        );

        assertEquals(
                service.bufferBeforeMinutes(),
                restored.bufferBeforeMinutes()
        );

        assertEquals(
                service.bufferAfterMinutes(),
                restored.bufferAfterMinutes()
        );

        assertEquals(
                service.categoryId(),
                restored.categoryId()
        );

        assertEquals(
                service.createdAt(),
                restored.createdAt()
        );

        assertTrue(restored.publicVisible());
    }

    @Test
    void shouldPreserveVisibilityDuringRepeatedMapping() {

        SpaService published =
                service.changeVisibility(true);

        SpaServiceJpaEntity firstEntity =
                new SpaServiceJpaEntity(published);

        SpaServiceJpaEntity secondEntity =
                new SpaServiceJpaEntity(
                        firstEntity.toDomain()
                );

        assertEquals(
                published,
                secondEntity.toDomain()
        );

        assertTrue(
                secondEntity.toDomain().publicVisible()
        );
    }
}
