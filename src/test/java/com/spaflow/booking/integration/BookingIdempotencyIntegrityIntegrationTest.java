package com.spaflow.booking.integration;

import com.spaflow.booking.application.port.out.BookingIdempotencyPort;
import com.spaflow.booking.support.PublicBookingIntegrationTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

import java.sql.SQLException;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

class BookingIdempotencyIntegrityIntegrationTest extends PublicBookingIntegrationTestSupport {

    private static final String REQUEST_HASH = "a".repeat(64);

    @Autowired
    private BookingIdempotencyPort idempotency;

    private PublicBookingFixture tenantA;
    private PublicBookingFixture tenantB;

    @BeforeEach
    void initializeFixtures() throws Exception {

        tenantA = createPublicBooking();
        tenantB = createPublicBooking();

        assertThat(tenantA.tenantId())
                .isNotEqualTo(tenantB.tenantId());

        assertThat(tenantA.bookingId())
                .isNotEqualTo(tenantB.bookingId());
    }

    // =====================================================
    // IDEM01 - REFERENCIA AO MESMO TENANT
    // =====================================================

    @Test
    void shouldAcceptBookingFromSameTenant() {

        String key = newKey();

        insert(
                tenantA.tenantId(),
                key,
                tenantA.bookingId()
        );

        assertThat(findBookingId(
                tenantA.tenantId(),
                key
        )).isEqualTo(tenantA.bookingId());

        assertThat(count(
                tenantA.tenantId(),
                key
        )).isEqualTo(1);
    }

    // =====================================================
    // IDEM02 - REFERENCIA A OUTRO TENANT
    // =====================================================

    @Test
    void shouldRejectBookingFromAnotherTenant() {

        String key = newKey();

        assertSqlState(
                "23503",
                () -> insert(
                        tenantA.tenantId(),
                        key,
                        tenantB.bookingId()
                )
        );

        assertThat(count(
                tenantA.tenantId(),
                key
        )).isZero();
    }

    // =====================================================
    // IDEM03 - AGENDAMENTO INEXISTENTE
    // =====================================================

    @Test
    void shouldRejectNonexistentBooking() {

        String key = newKey();

        assertSqlState(
                "23503",
                () -> insert(
                        tenantA.tenantId(),
                        key,
                        UUID.randomUUID()
                )
        );

        assertThat(count(
                tenantA.tenantId(),
                key
        )).isZero();
    }

    // =====================================================
    // IDEM04 - MESMA CHAVE EM TENANTS DIFERENTES
    // =====================================================

    @Test
    void shouldAllowSameKeyAcrossDifferentTenants() {

        String key = newKey();

        insert(
                tenantA.tenantId(),
                key,
                tenantA.bookingId()
        );

        insert(
                tenantB.tenantId(),
                key,
                tenantB.bookingId()
        );

        assertThat(findBookingId(
                tenantA.tenantId(),
                key
        )).isEqualTo(tenantA.bookingId());

        assertThat(findBookingId(
                tenantB.tenantId(),
                key
        )).isEqualTo(tenantB.bookingId());

        assertThat(count(
                tenantA.tenantId(),
                key
        )).isEqualTo(1);

        assertThat(count(
                tenantB.tenantId(),
                key
        )).isEqualTo(1);
    }

    // =====================================================
    // IDEM05 - CHAVE DUPLICADA NO MESMO TENANT
    // =====================================================

    @Test
    void shouldRejectDuplicateKeyWithinSameTenant() {

        String key = newKey();

        insert(
                tenantA.tenantId(),
                key,
                tenantA.bookingId()
        );

        assertSqlState(
                "23505",
                () -> insert(
                        tenantA.tenantId(),
                        key,
                        tenantA.bookingId()
                )
        );

        assertThat(count(
                tenantA.tenantId(),
                key
        )).isEqualTo(1);

        assertThat(findBookingId(
                tenantA.tenantId(),
                key
        )).isEqualTo(tenantA.bookingId());
    }

    // =====================================================
    // IDEM07 - MIGRATION E CONSTRAINT
    // =====================================================

    @Test
    void shouldHaveMigrationV039Installed() {

        Boolean installed = jdbc.queryForObject("""
                        SELECT EXISTS (
                            SELECT 1
                            FROM flyway_schema_history
                            WHERE version = '039'
                              AND success = TRUE
                        )
                        """,
                Boolean.class
        );

        assertThat(installed).isTrue();

        Boolean validated = jdbc.queryForObject("""
                        SELECT convalidated
                        FROM pg_constraint
                        WHERE conrelid =
                            'public.booking_idempotency'::regclass
                          AND conname =
                            'fk_booking_idempotency_booking'
                          AND contype = 'f'
                        """,
                Boolean.class
        );

        assertThat(validated).isTrue();

        String definition = jdbc.queryForObject("""
                        SELECT pg_get_constraintdef(oid)
                        FROM pg_constraint
                        WHERE conrelid =
                            'public.booking_idempotency'::regclass
                          AND conname =
                            'fk_booking_idempotency_booking'
                        """,
                String.class
        );

        assertThat(definition)
                .contains(
                        "FOREIGN KEY (tenant_id, booking_id)"
                )
                .contains(
                        "REFERENCES appointments(tenant_id, id)"
                );
    }

    // =====================================================
    // IDEM09 - RESERVA DE CHAVE COM BOOKING_ID NULO
    // =====================================================

    @Test
    void shouldAllowClaimWithoutBookingId() {

        String key = newKey();

        boolean claimed = idempotency.claim(
                tenantA.tenantId(),
                key,
                REQUEST_HASH
        );

        assertThat(claimed).isTrue();

        var entry = idempotency.find(
                tenantA.tenantId(),
                key
        ).orElseThrow();

        assertThat(entry.bookingId()).isNull();

        assertThat(entry.requestHash())
                .isEqualTo(REQUEST_HASH);

        assertThat(count(
                tenantA.tenantId(),
                key
        )).isEqualTo(1);
    }

    // =====================================================
    // IDEM10 - COMPLETAR COM BOOKING DE OUTRO TENANT
    // =====================================================

    @Test
    void shouldRejectCompletionWithBookingFromAnotherTenant() {

        String key = newKey();

        assertThat(idempotency.claim(
                tenantA.tenantId(),
                key,
                REQUEST_HASH
        )).isTrue();

        assertSqlState(
                "23503",
                () -> idempotency.complete(
                        tenantA.tenantId(),
                        key,
                        tenantB.bookingId()
                )
        );

        var entry = idempotency.find(
                tenantA.tenantId(),
                key
        ).orElseThrow();

        assertThat(entry.bookingId()).isNull();

        assertThat(entry.requestHash())
                .isEqualTo(REQUEST_HASH);

        assertThat(count(
                tenantA.tenantId(),
                key
        )).isEqualTo(1);

        // A tentativa invalida não deve impedir
        // uma conclusao posterior com o booking correto.

        idempotency.complete(
                tenantA.tenantId(),
                key,
                tenantA.bookingId()
        );

        assertThat(findBookingId(
                tenantA.tenantId(),
                key
        )).isEqualTo(tenantA.bookingId());
    }

    // =====================================================
    // HELPERS
    // =====================================================

    private String newKey() {

        return "integrity-" + UUID.randomUUID();
    }

    private void insert(
            UUID tenantId,
            String key,
            UUID bookingId
    ) {

        jdbc.update("""
                        INSERT INTO booking_idempotency (
                            tenant_id,
                            idempotency_key,
                            request_hash,
                            booking_id
                        )
                        VALUES (?, ?, ?, ?)
                        """,
                tenantId,
                key,
                REQUEST_HASH,
                bookingId
        );
    }

    private UUID findBookingId(
            UUID tenantId,
            String key
    ) {

        return jdbc.queryForObject("""
                        SELECT booking_id
                        FROM booking_idempotency
                        WHERE tenant_id = ?
                          AND idempotency_key = ?
                        """,
                UUID.class,
                tenantId,
                key
        );
    }

    private long count(
            UUID tenantId,
            String key
    ) {

        Long result = jdbc.queryForObject("""
                        SELECT COUNT(*)
                        FROM booking_idempotency
                        WHERE tenant_id = ?
                          AND idempotency_key = ?
                        """,
                Long.class,
                tenantId,
                key
        );

        return result == null ? 0L : result;
    }

    private void assertSqlState(
            String expectedState,
            Runnable operation
    ) {

        DataIntegrityViolationException exception =
                assertThrows(
                        DataIntegrityViolationException.class,
                        operation::run
                );

        Throwable cause = exception;

        while (cause != null) {

            if (cause instanceof SQLException sqlException
                    && expectedState.equals(
                    sqlException.getSQLState()
            )) {

                return;
            }

            cause = cause.getCause();
        }

        throw new AssertionError(
                "SQLSTATE esperado: " + expectedState,
                exception
        );
    }
}
