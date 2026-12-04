package com.spaflow.professional.adapter.out.persistence;

import com.spaflow.booking.support.PublicBookingIntegrationTestSupport;
import com.spaflow.professional.application.port.out.ProfessionalRepositoryPort;
import com.spaflow.professional.domain.model.Professional;
import com.spaflow.professional.domain.model.ProfessionalStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.UUID;
import java.util.function.UnaryOperator;

import static org.assertj.core.api.Assertions.assertThat;

class ProfessionalVisibilityPersistenceIntegrationTest extends PublicBookingIntegrationTestSupport {

    @Autowired
    private ProfessionalRepositoryPort repository;

    // =========================================================
    // RECUPERAÇÃO DE REGISTROS EXISTENTES
    // =========================================================

    @Test
    void shouldRestorePreviouslyPublishedProfessional() {

        Fixture fixture = createFixture();

        Professional restored = reload(
                fixture.tenantId(),
                fixture.professionalId()
        );

        assertThat(restored.publicVisible()).isTrue();

        assertThat(restored.isPubliclyAvailable()).isTrue();

        assertThat(restored.status())
                .isEqualTo(ProfessionalStatus.ACTIVE);

        assertDatabaseVisibility(
                fixture.tenantId(),
                fixture.professionalId(),
                true
        );
    }

    // =========================================================
    // CRIAÇÃO
    // =========================================================

    @Test
    void shouldPersistNewProfessionalAsUnpublished() {

        Fixture fixture = createFixture();

        Professional created = Professional.create(
                fixture.tenantId(),
                "Nova profissional",
                "professional-" + UUID.randomUUID()
                        + "@example.com",
                null,
                "Profissional de teste"
        );

        transactions.executeWithoutResult(status ->
                repository.save(created)
        );

        Professional restored = reload(
                fixture.tenantId(),
                created.id()
        );

        assertThat(restored.publicVisible()).isFalse();

        assertThat(restored.isPubliclyAvailable()).isFalse();

        assertThat(restored.canReceiveAppointments()).isTrue();

        assertDatabaseVisibility(
                fixture.tenantId(),
                created.id(),
                false
        );
    }

    // =========================================================
    // PUBLICAÇÃO E DESPUBLICAÇÃO
    // =========================================================

    @Test
    void shouldPersistProfessionalPublication() {

        Fixture fixture = createFixture();

        mutate(
                fixture,
                professional ->
                        professional.changeVisibility(false)
        );

        assertDatabaseVisibility(
                fixture.tenantId(),
                fixture.professionalId(),
                false
        );

        mutate(
                fixture,
                professional ->
                        professional.changeVisibility(true)
        );

        Professional restored = reload(
                fixture.tenantId(),
                fixture.professionalId()
        );

        assertThat(restored.publicVisible()).isTrue();

        assertThat(restored.isPubliclyAvailable()).isTrue();

        assertDatabaseVisibility(
                fixture.tenantId(),
                fixture.professionalId(),
                true
        );
    }

    @Test
    void shouldPersistProfessionalUnpublication() {

        Fixture fixture = createFixture();

        mutate(
                fixture,
                professional ->
                        professional.changeVisibility(false)
        );

        Professional restored = reload(
                fixture.tenantId(),
                fixture.professionalId()
        );

        assertThat(restored.publicVisible()).isFalse();

        assertThat(restored.isPubliclyAvailable()).isFalse();

        assertThat(restored.canReceiveAppointments()).isTrue();

        assertThat(restored.status())
                .isEqualTo(ProfessionalStatus.ACTIVE);

        assertDatabaseVisibility(
                fixture.tenantId(),
                fixture.professionalId(),
                false
        );
    }

    // =========================================================
    // PRESERVAÇÃO DA VISIBILIDADE
    // =========================================================

    @Test
    void shouldPreserveVisibilityDuringProfileUpdate() {

        Fixture fixture = createFixture();

        mutate(
                fixture,
                professional -> professional.update(
                        "Profissional Atualizada",
                        "updated-" + UUID.randomUUID()
                                + "@example.com",
                        professional.phone(),
                        "Biografia atualizada"
                )
        );

        Professional restored = reload(
                fixture.tenantId(),
                fixture.professionalId()
        );

        assertThat(restored.fullName())
                .isEqualTo("Profissional Atualizada");

        assertThat(restored.publicVisible()).isTrue();

        assertThat(restored.isPubliclyAvailable()).isTrue();

        assertDatabaseVisibility(
                fixture.tenantId(),
                fixture.professionalId(),
                true
        );
    }

    @Test
    void shouldPreserveVisibilityDuringStatusUpdate() {

        Fixture fixture = createFixture();

        mutate(
                fixture,
                professional -> professional.changeStatus(
                        ProfessionalStatus.INACTIVE
                )
        );

        Professional restored = reload(
                fixture.tenantId(),
                fixture.professionalId()
        );

        assertThat(restored.status())
                .isEqualTo(ProfessionalStatus.INACTIVE);

        assertThat(restored.publicVisible()).isTrue();

        assertThat(restored.isPubliclyAvailable()).isFalse();

        assertThat(restored.canReceiveAppointments()).isFalse();

        assertDatabaseVisibility(
                fixture.tenantId(),
                fixture.professionalId(),
                true
        );
    }

    @Test
    void shouldRestorePublicEligibilityAfterReactivation() {

        Fixture fixture = createFixture();

        mutate(
                fixture,
                professional -> professional.changeStatus(
                        ProfessionalStatus.INACTIVE
                )
        );

        mutate(
                fixture,
                professional -> professional.changeStatus(
                        ProfessionalStatus.ACTIVE
                )
        );

        Professional restored = reload(
                fixture.tenantId(),
                fixture.professionalId()
        );

        assertThat(restored.publicVisible()).isTrue();

        assertThat(restored.isPubliclyAvailable()).isTrue();

        assertThat(restored.status())
                .isEqualTo(ProfessionalStatus.ACTIVE);

        assertDatabaseVisibility(
                fixture.tenantId(),
                fixture.professionalId(),
                true
        );
    }

    // =========================================================
    // ISOLAMENTO MULTI-TENANT
    // =========================================================

    @Test
    void shouldNotRestoreProfessionalFromAnotherTenant() {

        Fixture tenantA = createFixture();

        Fixture tenantB = createFixture();

        assertThat(
                repository.findByIdAndTenantId(
                        tenantA.professionalId(),
                        tenantB.tenantId()
                )
        ).isEmpty();

        assertThat(
                repository.findByIdAndTenantId(
                        tenantB.professionalId(),
                        tenantA.tenantId()
                )
        ).isEmpty();

        assertDatabaseVisibility(
                tenantA.tenantId(),
                tenantA.professionalId(),
                true
        );

        assertDatabaseVisibility(
                tenantB.tenantId(),
                tenantB.professionalId(),
                true
        );
    }

    // =========================================================
    // CONSISTÊNCIA TRANSACIONAL
    // =========================================================

    @Test
    void shouldRollbackProfessionalVisibilityUpdate() {

        Fixture fixture = createFixture();

        transactions.executeWithoutResult(status -> {

            Professional current = repository
                    .findByIdAndTenantId(
                            fixture.professionalId(),
                            fixture.tenantId()
                    )
                    .orElseThrow();

            repository.save(
                    current.changeVisibility(false)
            );

            assertDatabaseVisibility(
                    fixture.tenantId(),
                    fixture.professionalId(),
                    false
            );

            status.setRollbackOnly();
        });

        Professional restored = reload(
                fixture.tenantId(),
                fixture.professionalId()
        );

        assertThat(restored.publicVisible()).isTrue();

        assertDatabaseVisibility(
                fixture.tenantId(),
                fixture.professionalId(),
                true
        );
    }

    @Test
    void shouldPreserveUpdatedAtWhenVisibilityDoesNotChange() {

        Fixture fixture = createFixture();

        Professional before = reload(
                fixture.tenantId(),
                fixture.professionalId()
        );

        mutate(
                fixture,
                professional ->
                        professional.changeVisibility(true)
        );

        Professional after = reload(
                fixture.tenantId(),
                fixture.professionalId()
        );

        assertThat(after.publicVisible()).isTrue();

        assertThat(after.updatedAt())
                .isEqualTo(before.updatedAt());

        assertThat(after.createdAt())
                .isEqualTo(before.createdAt());

        assertThat(after).isEqualTo(before);

        assertDatabaseVisibility(
                fixture.tenantId(),
                fixture.professionalId(),
                true
        );
    }

    // =========================================================
    // HELPERS
    // =========================================================

    private Professional reload(
            UUID tenantId,
            UUID professionalId
    ) {

        return transactions.execute(status ->
                repository.findByIdAndTenantId(
                        professionalId,
                        tenantId
                ).orElseThrow()
        );
    }

    private void mutate(
            Fixture fixture,
            UnaryOperator<Professional> mutation
    ) {

        transactions.executeWithoutResult(status -> {

            Professional current = repository
                    .findByIdAndTenantId(
                            fixture.professionalId(),
                            fixture.tenantId()
                    )
                    .orElseThrow();

            repository.save(
                    mutation.apply(current)
            );
        });
    }

    private void assertDatabaseVisibility(
            UUID tenantId,
            UUID professionalId,
            boolean expected
    ) {

        Boolean actual = jdbc.queryForObject(
                """
                        SELECT public_visible
                        FROM professionals
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                Boolean.class,
                tenantId,
                professionalId
        );

        assertThat(actual).isEqualTo(expected);
    }
}
