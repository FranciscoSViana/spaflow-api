package com.spaflow.professional.adapter.out.persistence;

import com.spaflow.professional.domain.model.Professional;
import com.spaflow.professional.domain.model.ProfessionalStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ProfessionalVisibilityMappingTest {

    private Professional professional;

    @BeforeEach
    void setUp() {

        professional = Professional.create(
                UUID.randomUUID(),
                "Ana Oliveira",
                "ana@example.com",
                null,
                "Massoterapeuta"
        );
    }

    @Test
    void shouldMapUnpublishedProfessional() {

        ProfessionalJpaEntity entity =
                new ProfessionalJpaEntity(professional);

        Professional restored = entity.toDomain();

        assertFalse(restored.publicVisible());

        assertEquals(professional, restored);
    }

    @Test
    void shouldMapPublishedProfessional() {

        Professional published =
                professional.changeVisibility(true);

        ProfessionalJpaEntity entity =
                new ProfessionalJpaEntity(published);

        Professional restored = entity.toDomain();

        assertTrue(restored.publicVisible());

        assertEquals(published, restored);
    }

    @Test
    void shouldUpdateVisibilityFromFalseToTrue() {

        ProfessionalJpaEntity entity =
                new ProfessionalJpaEntity(professional);

        Professional published =
                professional.changeVisibility(true);

        entity.update(published);

        assertTrue(entity.toDomain().publicVisible());

        assertEquals(published, entity.toDomain());
    }

    @Test
    void shouldUpdateVisibilityFromTrueToFalse() {

        Professional published =
                professional.changeVisibility(true);

        ProfessionalJpaEntity entity =
                new ProfessionalJpaEntity(published);

        Professional unpublished =
                published.changeVisibility(false);

        entity.update(unpublished);

        assertFalse(entity.toDomain().publicVisible());

        assertEquals(unpublished, entity.toDomain());
    }

    @Test
    void shouldPreserveVisibilityDuringProfileUpdate() {

        Professional published =
                professional.changeVisibility(true);

        ProfessionalJpaEntity entity =
                new ProfessionalJpaEntity(published);

        Professional updated = entity.toDomain().update(
                "Ana Oliveira Atualizada",
                "ana.updated@example.com",
                null,
                "Nova descrição"
        );

        entity.update(updated);

        Professional restored = entity.toDomain();

        assertTrue(restored.publicVisible());

        assertEquals(
                "Ana Oliveira Atualizada",
                restored.fullName()
        );

        assertEquals(updated, restored);
    }

    @Test
    void shouldPreserveVisibilityDuringStatusUpdate() {

        Professional published =
                professional.changeVisibility(true);

        ProfessionalJpaEntity entity =
                new ProfessionalJpaEntity(published);

        Professional inactive = entity.toDomain()
                .changeStatus(ProfessionalStatus.INACTIVE);

        entity.update(inactive);

        Professional restored = entity.toDomain();

        assertTrue(restored.publicVisible());

        assertFalse(restored.isPubliclyAvailable());

        assertEquals(
                ProfessionalStatus.INACTIVE,
                restored.status()
        );
    }

    @Test
    void shouldRejectUpdateWithDifferentIdentity() {

        ProfessionalJpaEntity entity =
                new ProfessionalJpaEntity(professional);

        Professional another = Professional.create(
                professional.tenantId(),
                "Outra profissional",
                null,
                null,
                null
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> entity.update(another)
        );

        assertEquals(professional, entity.toDomain());
    }

    @Test
    void shouldRejectUpdateWithDifferentTenant() {

        ProfessionalJpaEntity entity =
                new ProfessionalJpaEntity(professional);

        Professional anotherTenant = new Professional(
                professional.id(),
                UUID.randomUUID(),
                professional.fullName(),
                professional.email(),
                professional.phone(),
                professional.biography(),
                professional.status(),
                true,
                professional.createdAt(),
                professional.updatedAt()
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> entity.update(anotherTenant)
        );

        assertEquals(professional, entity.toDomain());
    }
}
