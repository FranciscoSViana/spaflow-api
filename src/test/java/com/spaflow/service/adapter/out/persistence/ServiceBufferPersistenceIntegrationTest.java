package com.spaflow.service.adapter.out.persistence;

import com.spaflow.booking.support.PublicBookingIntegrationTestSupport;
import com.spaflow.service.application.port.in.ManageServiceCatalogUseCase;
import com.spaflow.service.application.port.out.SpaServiceRepositoryPort;
import com.spaflow.service.domain.model.ServiceCategory;
import com.spaflow.service.domain.model.SpaService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

class ServiceBufferPersistenceIntegrationTest extends PublicBookingIntegrationTestSupport {

    private static final BigDecimal PRICE = new BigDecimal("180.00");

    @Autowired
    private ManageServiceCatalogUseCase catalog;

    @Autowired
    private SpaServiceRepositoryPort repository;

    // =========================================================
    // MIGRATION E VALORES PADRÃO
    // =========================================================

    @Test
    void shouldApplyDatabaseDefaultBuffers() {

        Fixture fixture = createFixture();

        assertDatabaseBuffers(
                fixture.tenantId(),
                fixture.serviceId(),
                0,
                0
        );

        SpaService persisted = repository
                .findByIdAndTenantId(
                        fixture.serviceId(),
                        fixture.tenantId()
                )
                .orElseThrow();

        assertThat(persisted.bufferBeforeMinutes())
                .isZero();

        assertThat(persisted.bufferAfterMinutes())
                .isZero();

        assertThat(persisted.totalOccupiedMinutes())
                .isEqualTo(60);
    }

    // =========================================================
    // CRIAÇÃO
    // =========================================================

    @Test
    void shouldPersistZeroBuffersWhenOmitted() {

        Fixture fixture = createFixture();

        SpaService service = createService(
                fixture.tenantId(),
                null,
                null
        );

        assertThat(service.bufferBeforeMinutes())
                .isZero();

        assertThat(service.bufferAfterMinutes())
                .isZero();

        assertDatabaseBuffers(
                fixture.tenantId(),
                service.id(),
                0,
                0
        );
    }

    @Test
    void shouldPersistConfiguredBuffers() {

        Fixture fixture = createFixture();

        SpaService service = createService(
                fixture.tenantId(),
                10,
                15
        );

        assertThat(service.bufferBeforeMinutes())
                .isEqualTo(10);

        assertThat(service.bufferAfterMinutes())
                .isEqualTo(15);

        assertThat(service.totalOccupiedMinutes())
                .isEqualTo(85);

        assertDatabaseBuffers(
                fixture.tenantId(),
                service.id(),
                10,
                15
        );
    }

    // =========================================================
    // RECUPERAÇÃO VIA JPA
    // =========================================================

    @Test
    void shouldRestoreBuffersFromPersistence() {

        Fixture fixture = createFixture();

        SpaService created = createService(
                fixture.tenantId(),
                10,
                15
        );

        SpaService restored = repository
                .findByIdAndTenantId(
                        created.id(),
                        fixture.tenantId()
                )
                .orElseThrow();

        assertThat(restored.id())
                .isEqualTo(created.id());

        assertThat(restored.tenantId())
                .isEqualTo(fixture.tenantId());

        assertThat(restored.durationMinutes())
                .isEqualTo(60);

        assertThat(restored.bufferBeforeMinutes())
                .isEqualTo(10);

        assertThat(restored.bufferAfterMinutes())
                .isEqualTo(15);

        assertThat(restored.totalOccupiedMinutes())
                .isEqualTo(85);

        assertThat(restored.price())
                .isEqualByComparingTo(PRICE);
    }

    // =========================================================
    // ATUALIZAÇÃO
    // =========================================================

    @Test
    void shouldPreserveBuffersWhenUpdateOmitsThem() {

        Fixture fixture = createFixture();

        SpaService created = createService(
                fixture.tenantId(),
                10,
                15
        );

        SpaService updated = updateService(
                created,
                75,
                null,
                null
        );

        assertThat(updated.durationMinutes())
                .isEqualTo(75);

        assertThat(updated.bufferBeforeMinutes())
                .isEqualTo(10);

        assertThat(updated.bufferAfterMinutes())
                .isEqualTo(15);

        assertThat(updated.totalOccupiedMinutes())
                .isEqualTo(100);

        assertDatabaseBuffers(
                fixture.tenantId(),
                created.id(),
                10,
                15
        );
    }

    @Test
    void shouldRemoveBuffersWhenExplicitlySetToZero() {

        Fixture fixture = createFixture();

        SpaService created = createService(
                fixture.tenantId(),
                10,
                15
        );

        SpaService updated = updateService(
                created,
                60,
                0,
                0
        );

        assertThat(updated.bufferBeforeMinutes())
                .isZero();

        assertThat(updated.bufferAfterMinutes())
                .isZero();

        assertThat(updated.totalOccupiedMinutes())
                .isEqualTo(60);

        assertDatabaseBuffers(
                fixture.tenantId(),
                created.id(),
                0,
                0
        );
    }

    @Test
    void shouldUpdateOnlyProvidedBuffer() {

        Fixture fixture = createFixture();

        SpaService created = createService(
                fixture.tenantId(),
                10,
                15
        );

        SpaService updated = updateService(
                created,
                60,
                null,
                30
        );

        assertThat(updated.bufferBeforeMinutes())
                .isEqualTo(10);

        assertThat(updated.bufferAfterMinutes())
                .isEqualTo(30);

        assertThat(updated.totalOccupiedMinutes())
                .isEqualTo(100);

        assertDatabaseBuffers(
                fixture.tenantId(),
                created.id(),
                10,
                30
        );
    }

    // =========================================================
    // LIMITES PERMITIDOS
    // =========================================================

    @ParameterizedTest
    @CsvSource({
            "0, 0",
            "240, 0",
            "0, 240",
            "240, 240"
    })
    void shouldPersistValidBoundaryBuffers(
            int before,
            int after
    ) {

        Fixture fixture = createFixture();

        SpaService service = createService(
                fixture.tenantId(),
                before,
                after
        );

        assertDatabaseBuffers(
                fixture.tenantId(),
                service.id(),
                before,
                after
        );

        assertThat(service.totalOccupiedMinutes())
                .isEqualTo(60 + before + after);
    }

    // =========================================================
    // CONSTRAINTS DO POSTGRESQL
    // =========================================================

    @ParameterizedTest
    @CsvSource({
            "-1, 0, ck_spa_services_buffer_before",
            "241, 0, ck_spa_services_buffer_before",
            "0, -1, ck_spa_services_buffer_after",
            "0, 241, ck_spa_services_buffer_after"
    })
    void shouldRejectInvalidBuffersDirectlyInDatabase(
            int before,
            int after,
            String expectedConstraint
    ) {

        Fixture fixture = createFixture();

        DataIntegrityViolationException exception =
                catchThrowableOfType(
                        DataIntegrityViolationException.class,
                        () -> jdbc.update(
                                """
                                UPDATE spa_services
                                   SET buffer_before_minutes = ?,
                                       buffer_after_minutes = ?
                                 WHERE tenant_id = ?
                                   AND id = ?
                                """,
                                before,
                                after,
                                fixture.tenantId(),
                                fixture.serviceId()
                        )
                );

        assertThat(exception)
                .isNotNull();

        assertThat(hasSqlState(exception, "23514"))
                .isTrue();

        assertThat(exception.getMostSpecificCause()
                .getMessage())
                .contains(expectedConstraint);

        // O UPDATE inválido não deve alterar o registro.
        assertDatabaseBuffers(
                fixture.tenantId(),
                fixture.serviceId(),
                0,
                0
        );
    }

    // =========================================================
    // ISOLAMENTO MULTI-TENANT
    // =========================================================

    @Test
    void shouldNotRestoreServiceFromAnotherTenant() {

        Fixture tenantA = createFixture();
        Fixture tenantB = createFixture();

        SpaService service = createService(
                tenantA.tenantId(),
                10,
                15
        );

        assertThat(repository.findByIdAndTenantId(
                service.id(),
                tenantB.tenantId()
        )).isEmpty();

        assertThat(repository.findByIdAndTenantId(
                service.id(),
                tenantA.tenantId()
        )).isPresent();
    }

    // =========================================================
    // MÉTODOS AUXILIARES
    // =========================================================

    private SpaService createService(
            UUID tenantId,
            Integer before,
            Integer after
    ) {

        ServiceCategory category =
                catalog.createCategory(
                        tenantId,
                        "Categoria " + UUID.randomUUID(),
                        "Categoria de integração"
                );

        return catalog.createService(
                tenantId,
                category.id(),
                "Serviço " + UUID.randomUUID(),
                "Serviço para validação de buffers",
                60,
                before,
                after,
                PRICE
        );
    }

    private SpaService updateService(
            SpaService current,
            int duration,
            Integer before,
            Integer after
    ) {

        return catalog.updateService(
                current.tenantId(),
                current.id(),
                current.categoryId(),
                current.name(),
                current.description(),
                duration,
                before,
                after,
                current.price()
        );
    }

    private void assertDatabaseBuffers(
            UUID tenantId,
            UUID serviceId,
            int expectedBefore,
            int expectedAfter
    ) {

        PersistedBuffers buffers = jdbc.queryForObject(
                """
                SELECT buffer_before_minutes,
                       buffer_after_minutes
                  FROM spa_services
                 WHERE tenant_id = ?
                   AND id = ?
                """,
                (rs, rowNum) -> new PersistedBuffers(
                        rs.getInt("buffer_before_minutes"),
                        rs.getInt("buffer_after_minutes")
                ),
                tenantId,
                serviceId
        );

        assertThat(buffers)
                .isEqualTo(
                        new PersistedBuffers(
                                expectedBefore,
                                expectedAfter
                        )
                );
    }

    private static boolean hasSqlState(
            Throwable exception,
            String expectedState
    ) {

        Throwable current = exception;

        while (current != null) {

            if (current instanceof SQLException sqlException
                    && expectedState.equals(
                    sqlException.getSQLState()
            )) {

                return true;
            }

            current = current.getCause();
        }

        return false;
    }

    private record PersistedBuffers(
            int before,
            int after
    ) {
    }
}
