package com.spaflow.professional.domain.model;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ProfessionalVisibilityTest {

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
    void shouldCreateProfessionalWithoutPublicVisibility() {

        assertFalse(professional.publicVisible());

        assertFalse(professional.isPubliclyAvailable());

        assertTrue(professional.canReceiveAppointments());

        assertEquals(
                ProfessionalStatus.ACTIVE,
                professional.status()
        );
    }

    @Test
    void shouldPublishProfessional() {

        Professional published =
                professional.changeVisibility(true);

        assertTrue(published.publicVisible());

        assertTrue(published.isPubliclyAvailable());

        assertEquals(professional.id(), published.id());

        assertEquals(
                professional.tenantId(),
                published.tenantId()
        );

        assertEquals(
                professional.createdAt(),
                published.createdAt()
        );

        assertFalse(
                published.updatedAt()
                        .isBefore(professional.updatedAt())
        );

        assertFalse(professional.publicVisible());
    }

    @Test
    void shouldUnpublishProfessionalWithoutChangingStatus() {

        Professional unpublished = professional
                .changeVisibility(true)
                .changeVisibility(false);

        assertFalse(unpublished.publicVisible());

        assertFalse(unpublished.isPubliclyAvailable());

        assertTrue(unpublished.canReceiveAppointments());

        assertEquals(
                ProfessionalStatus.ACTIVE,
                unpublished.status()
        );
    }

    @Test
    void shouldKeepSameInstanceWhenVisibilityDoesNotChange() {

        assertSame(
                professional,
                professional.changeVisibility(false)
        );

        Professional published =
                professional.changeVisibility(true);

        assertSame(
                published,
                published.changeVisibility(true)
        );
    }

    @Test
    void shouldPreserveVisibilityWhenUpdatingProfessional() {

        Professional published =
                professional.changeVisibility(true);

        Professional updated = published.update(
                "Ana Oliveira Atualizada",
                "ana.updated@example.com",
                null,
                "Nova descrição"
        );

        assertTrue(updated.publicVisible());

        assertTrue(updated.isPubliclyAvailable());

        assertEquals(
                "Ana Oliveira Atualizada",
                updated.fullName()
        );

        assertEquals(published.id(), updated.id());
    }

    @Test
    void shouldHideInactiveProfessionalEvenWhenPublished() {

        Professional inactive = professional
                .changeVisibility(true)
                .changeStatus(ProfessionalStatus.INACTIVE);

        assertTrue(inactive.publicVisible());

        assertFalse(inactive.isPubliclyAvailable());

        assertFalse(inactive.canReceiveAppointments());
    }

    @Test
    void shouldRestorePublicEligibilityWhenReactivated() {

        Professional reactivated = professional
                .changeVisibility(true)
                .changeStatus(ProfessionalStatus.INACTIVE)
                .changeStatus(ProfessionalStatus.ACTIVE);

        assertTrue(reactivated.publicVisible());

        assertTrue(reactivated.isPubliclyAvailable());

        assertTrue(reactivated.canReceiveAppointments());
    }

    @Test
    void shouldKeepUnpublishedProfessionalHiddenWhenReactivated() {

        Professional reactivated = professional
                .changeStatus(ProfessionalStatus.INACTIVE)
                .changeStatus(ProfessionalStatus.ACTIVE);

        assertFalse(reactivated.publicVisible());

        assertFalse(reactivated.isPubliclyAvailable());

        assertTrue(reactivated.canReceiveAppointments());
    }
}
