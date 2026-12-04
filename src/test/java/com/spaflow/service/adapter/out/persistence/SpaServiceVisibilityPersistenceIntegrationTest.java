package com.spaflow.service.adapter.out.persistence;

import com.spaflow.booking.support.PublicBookingIntegrationTestSupport;
import com.spaflow.service.application.port.out.SpaServiceRepositoryPort;
import com.spaflow.service.domain.model.ServiceStatus;
import com.spaflow.service.domain.model.SpaService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.function.UnaryOperator;

import static org.assertj.core.api.Assertions.assertThat;

class SpaServiceVisibilityPersistenceIntegrationTest
        extends PublicBookingIntegrationTestSupport {

    @Autowired
    private SpaServiceRepositoryPort repository;

    // =========================================================
    // RECUPERAÇÃO DE REGISTROS EXISTENTES
    // =========================================================

    @Test
    void shouldRestorePreviouslyPublishedService() {

        Fixture fixture = createFixture();

        SpaService restored = reload(
                fixture.tenantId(),
                fixture.serviceId()
        );

        assertThat(restored.publicVisible()).isTrue();

        assertThat(restored.isPubliclyAvailable()).isTrue();

        assertThat(restored.status())
                .isEqualTo(ServiceStatus.ACTIVE);

        assertDatabaseVisibility(
                fixture.tenantId(),
                fixture.serviceId(),
                true
        );
    }

    // =========================================================
    // CRIAÇÃO
    // =========================================================

    @Test
    void shouldPersistNewServiceAsUnpublished() {

        Fixture fixture = createFixture();

        SpaService existing = reload(
                fixture.tenantId(),
                fixture.serviceId()
        );

        SpaService created = SpaService.create(
                fixture.tenantId(),
                existing.categoryId(),
                "Novo serviço " + UUID.randomUUID(),
                "Serviço de teste",
                60,
                10,
                15,
                new BigDecimal("180.00")
        );

        transactions.executeWithoutResult(status ->
                repository.save(created)
        );

        SpaService restored = reload(
                fixture.tenantId(),
                created.id()
        );

        assertThat(restored.publicVisible()).isFalse();

        assertThat(restored.isPubliclyAvailable()).isFalse();

        assertThat(restored.status())
                .isEqualTo(ServiceStatus.ACTIVE);

        assertThat(restored.bufferBeforeMinutes())
                .isEqualTo(10);

        assertThat(restored.bufferAfterMinutes())
                .isEqualTo(15);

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
    void shouldPersistServicePublication() {

        Fixture fixture = createFixture();

        mutate(
                fixture,
                service -> service.changeVisibility(false)
        );

        assertDatabaseVisibility(
                fixture.tenantId(),
                fixture.serviceId(),
                false
        );

        mutate(
                fixture,
                service -> service.changeVisibility(true)
        );

        SpaService restored = reload(
                fixture.tenantId(),
                fixture.serviceId()
        );

        assertThat(restored.publicVisible()).isTrue();

        assertThat(restored.isPubliclyAvailable()).isTrue();

        assertDatabaseVisibility(
                fixture.tenantId(),
                fixture.serviceId(),
                true
        );
    }

    @Test
    void shouldPersistServiceUnpublication() {

        Fixture fixture = createFixture();

        mutate(
                fixture,
                service -> service.changeVisibility(false)
        );

        SpaService restored = reload(
                fixture.tenantId(),
                fixture.serviceId()
        );

        assertThat(restored.publicVisible()).isFalse();

        assertThat(restored.isPubliclyAvailable()).isFalse();

        assertThat(restored.status())
                .isEqualTo(ServiceStatus.ACTIVE);

        assertDatabaseVisibility(
                fixture.tenantId(),
                fixture.serviceId(),
                false
        );
    }

    // =========================================================
    // PRESERVAÇÃO DA VISIBILIDADE
    // =========================================================

    @Test
    void shouldPreserveVisibilityDuringCommercialUpdate() {

        Fixture fixture = createFixture();

        mutate(
                fixture,
                service -> service.update(
                        service.categoryId(),
                        "Massagem Terapêutica",
                        "Descrição atualizada",
                        90,
                        15,
                        20,
                        new BigDecimal("250.00")
                )
        );

        SpaService restored = reload(
                fixture.tenantId(),
                fixture.serviceId()
        );

        assertThat(restored.publicVisible()).isTrue();

        assertThat(restored.isPubliclyAvailable()).isTrue();

        assertThat(restored.name())
                .isEqualTo("Massagem Terapêutica");

        assertThat(restored.durationMinutes())
                .isEqualTo(90);

        assertThat(restored.bufferBeforeMinutes())
                .isEqualTo(15);

        assertThat(restored.bufferAfterMinutes())
                .isEqualTo(20);

        assertThat(restored.totalOccupiedMinutes())
                .isEqualTo(125);

        assertThat(restored.price())
                .isEqualByComparingTo("250.00");

        assertDatabaseVisibility(
                fixture.tenantId(),
                fixture.serviceId(),
                true
        );
    }

    @Test
    void shouldPreserveVisibilityDuringStatusUpdate() {

        Fixture fixture = createFixture();

        mutate(
                fixture,
                service -> service.changeStatus(
                        ServiceStatus.INACTIVE
                )
        );

        SpaService restored = reload(
                fixture.tenantId(),
                fixture.serviceId()
        );

        assertThat(restored.status())
                .isEqualTo(ServiceStatus.INACTIVE);

        assertThat(restored.publicVisible()).isTrue();

        assertThat(restored.isPubliclyAvailable()).isFalse();

        assertDatabaseVisibility(
                fixture.tenantId(),
                fixture.serviceId(),
                true
        );
    }

    @Test
    void shouldRestorePublicEligibilityAfterReactivation() {

        Fixture fixture = createFixture();

        mutate(
                fixture,
                service -> service.changeStatus(
                        ServiceStatus.INACTIVE
                )
        );

        mutate(
                fixture,
                service -> service.changeStatus(
                        ServiceStatus.ACTIVE
                )
        );

        SpaService restored = reload(
                fixture.tenantId(),
                fixture.serviceId()
        );

        assertThat(restored.publicVisible()).isTrue();

        assertThat(restored.isPubliclyAvailable()).isTrue();

        assertThat(restored.status())
                .isEqualTo(ServiceStatus.ACTIVE);

        assertDatabaseVisibility(
                fixture.tenantId(),
                fixture.serviceId(),
                true
        );
    }

    // =========================================================
    // ISOLAMENTO MULTI-TENANT
    // =========================================================

    @Test
    void shouldNotRestoreServiceFromAnotherTenant() {

        Fixture tenantA = createFixture();

        Fixture tenantB = createFixture();

        assertThat(
                repository.findByIdAndTenantId(
                        tenantA.serviceId(),
                        tenantB.tenantId()
                )
        ).isEmpty();

        assertThat(
                repository.findByIdAndTenantId(
                        tenantB.serviceId(),
                        tenantA.tenantId()
                )
        ).isEmpty();

        assertDatabaseVisibility(
                tenantA.tenantId(),
                tenantA.serviceId(),
                true
        );

        assertDatabaseVisibility(
                tenantB.tenantId(),
                tenantB.serviceId(),
                true
        );
    }

    // =========================================================
    // CONSISTÊNCIA TRANSACIONAL
    // =========================================================

    @Test
    void shouldRollbackServiceVisibilityUpdate() {

        Fixture fixture = createFixture();

        transactions.executeWithoutResult(status -> {

            SpaService current = repository
                    .findByIdAndTenantId(
                            fixture.serviceId(),
                            fixture.tenantId()
                    )
                    .orElseThrow();

            repository.save(
                    current.changeVisibility(false)
            );

            assertDatabaseVisibility(
                    fixture.tenantId(),
                    fixture.serviceId(),
                    false
            );

            status.setRollbackOnly();
        });

        SpaService restored = reload(
                fixture.tenantId(),
                fixture.serviceId()
        );

        assertThat(restored.publicVisible()).isTrue();

        assertDatabaseVisibility(
                fixture.tenantId(),
                fixture.serviceId(),
                true
        );
    }

    @Test
    void shouldPreserveUpdatedAtWhenVisibilityDoesNotChange() {

        Fixture fixture = createFixture();

        SpaService before = reload(
                fixture.tenantId(),
                fixture.serviceId()
        );

        mutate(
                fixture,
                service -> service.changeVisibility(true)
        );

        SpaService after = reload(
                fixture.tenantId(),
                fixture.serviceId()
        );

        assertThat(after.publicVisible()).isTrue();

        assertThat(after.updatedAt())
                .isEqualTo(before.updatedAt());

        assertThat(after.createdAt())
                .isEqualTo(before.createdAt());

        assertThat(after).isEqualTo(before);

        assertDatabaseVisibility(
                fixture.tenantId(),
                fixture.serviceId(),
                true
        );
    }

    // =========================================================
    // HELPERS
    // =========================================================

    private SpaService reload(
            UUID tenantId,
            UUID serviceId
    ) {

        return transactions.execute(status ->
                repository.findByIdAndTenantId(
                        serviceId,
                        tenantId
                ).orElseThrow()
        );
    }

    private void mutate(
            Fixture fixture,
            UnaryOperator<SpaService> mutation
    ) {

        transactions.executeWithoutResult(status -> {

            SpaService current = repository
                    .findByIdAndTenantId(
                            fixture.serviceId(),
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
            UUID serviceId,
            boolean expected
    ) {

        Boolean actual = jdbc.queryForObject(
                """
                        SELECT public_visible
                        FROM spa_services
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                Boolean.class,
                tenantId,
                serviceId
        );

        assertThat(actual).isEqualTo(expected);
    }
}
