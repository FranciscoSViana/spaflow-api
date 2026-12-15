package com.spaflow.service.domain.model;

import com.spaflow.service.domain.exception.ServiceDomainException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ServiceCategoryTest {

    private final UUID tenantId = UUID.randomUUID();

    private ServiceCategory createCategory() {

        return ServiceCategory.create(
                tenantId,
                "Massagens",
                "Tratamentos terapêuticos"
        );
    }

    @Test
    void shouldCreateActiveCategory() {

        var category = createCategory();

        assertNotNull(category.id());
        assertEquals(tenantId, category.tenantId());
        assertTrue(category.active());
        assertEquals("Massagens", category.name());
        assertEquals(
                category.createdAt(),
                category.updatedAt()
        );
    }

    @Test
    void shouldNormalizeCategoryName() {

        var category = ServiceCategory.create(
                tenantId,
                "  Tratamentos   Corporais  ",
                null
        );

        assertEquals(
                "Tratamentos Corporais",
                category.name()
        );
    }

    @Test
    void shouldNormalizeBlankDescription() {

        var category = ServiceCategory.create(
                tenantId,
                "Massagens",
                "   "
        );

        assertNull(category.description());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "   ", "\t"})
    void shouldRejectInvalidName(String name) {

        assertThrows(
                ServiceDomainException.class,
                () -> ServiceCategory.create(
                        tenantId,
                        name,
                        null
                )
        );
    }

    @Test
    void shouldRejectNameAboveMaximumLength() {

        assertThrows(
                ServiceDomainException.class,
                () -> ServiceCategory.create(
                        tenantId,
                        "a".repeat(101),
                        null
                )
        );
    }

    @Test
    void shouldRejectDescriptionAboveMaximumLength() {

        assertThrows(
                ServiceDomainException.class,
                () -> ServiceCategory.create(
                        tenantId,
                        "Massagens",
                        "a".repeat(501)
                )
        );
    }

    @Test
    void shouldUpdateCategoryPreservingIdentity() {

        var current = createCategory();

        var updated = current.update(
                "Tratamentos Corporais",
                "Nova descrição"
        );

        assertEquals(current.id(), updated.id());
        assertEquals(current.tenantId(), updated.tenantId());
        assertEquals(current.createdAt(), updated.createdAt());
        assertEquals(current.active(), updated.active());

        assertEquals(
                "Tratamentos Corporais",
                updated.name()
        );

        assertEquals(
                "Nova descrição",
                updated.description()
        );

        assertFalse(
                updated.updatedAt().isBefore(
                        current.updatedAt()
                )
        );
    }

    @Test
    void shouldKeepOriginalCategoryImmutable() {

        var current = createCategory();

        current.update("Outro nome", null);

        assertEquals("Massagens", current.name());
    }

    @Test
    void shouldNotUpdateUnchangedCategory() {

        var current = createCategory();

        var updated = current.update(
                current.name(),
                current.description()
        );

        assertSame(current, updated);
    }

    @Test
    void shouldNotUpdateEquivalentNormalizedCategory() {

        var current = createCategory();

        var updated = current.update(
                "  Massagens  ",
                " Tratamentos terapêuticos "
        );

        assertSame(current, updated);
    }

    @Test
    void shouldDeactivateCategory() {

        var current = createCategory();

        var updated = current.changeStatus(false);

        assertFalse(updated.active());
        assertTrue(current.active());
        assertEquals(current.id(), updated.id());
        assertEquals(current.tenantId(), updated.tenantId());
        assertEquals(current.createdAt(), updated.createdAt());
        assertEquals(current.name(), updated.name());
        assertEquals(
                current.description(),
                updated.description()
        );
    }

    @Test
    void shouldReactivateCategory() {

        var inactive = createCategory()
                .changeStatus(false);

        var active = inactive.changeStatus(true);

        assertTrue(active.active());
        assertEquals(inactive.id(), active.id());
    }

    @Test
    void shouldNotChangeIdenticalStatus() {

        var current = createCategory();

        assertSame(
                current,
                current.changeStatus(true)
        );
    }

    @Test
    void shouldPreserveInactiveStatusDuringUpdate() {

        var inactive = createCategory()
                .changeStatus(false);

        var updated = inactive.update(
                "Novo nome",
                null
        );

        assertFalse(updated.active());
    }

    @Test
    void shouldRejectInvalidUpdate() {

        var current = createCategory();

        assertThrows(
                ServiceDomainException.class,
                () -> current.update("", null)
        );
    }

    @Test
    void shouldNotMoveUpdatedAtBackwards() {

        Instant future = Instant.now()
                .plusSeconds(60);

        var current = new ServiceCategory(
                UUID.randomUUID(),
                tenantId,
                "Massagens",
                null,
                true,
                Instant.now(),
                future
        );

        var updated = current.update(
                "Novo nome",
                null
        );

        assertFalse(
                updated.updatedAt().isBefore(future)
        );
    }
}
