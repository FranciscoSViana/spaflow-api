package com.spaflow.availability.adapter.out.persistence;

import com.spaflow.availability.application.port.out.ProtectedBookingQueryPort;
import com.spaflow.availability.domain.model.ProtectedBooking;
import com.spaflow.booking.support.PublicBookingIntegrationTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class JdbcProtectedBookingQueryIntegrationTest extends PublicBookingIntegrationTestSupport {

    @Autowired
    private ProtectedBookingQueryPort query;

    private Fixture fixture;

    private PublicBookingFixture booking;

    private Instant referenceTime;

    @BeforeEach
    void prepareBooking() throws Exception {

        fixture = createFixture();

        booking = createPublicBooking(fixture);

        referenceTime = Instant.now()
                .truncatedTo(ChronoUnit.MICROS);
    }

    // =====================================================
    // STATUS DOS AGENDAMENTOS
    // =====================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "PENDING_CONFIRMATION",
            "CONFIRMED",
            "COMPLETED"
    })
    void shouldIncludeActiveBooking(String status) {

        setStatus(status);

        assertThat(findAll())
                .extracting(ProtectedBooking::bookingId)
                .containsExactly(booking.bookingId());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "CANCELLED",
            "NO_SHOW",
            "EXPIRED"
    })
    void shouldExcludeInactiveBooking(String status) {

        setStatus(status);

        assertThat(findAll()).isEmpty();
    }

    @Test
    void shouldExcludePendingBookingWithUnprocessedExpiration() {

        int updated = jdbc.update(
                """
                        UPDATE appointments
                           SET status = 'PENDING_CONFIRMATION',
                               expires_at = clock_timestamp()
                                   - INTERVAL '60 seconds',
                               updated_at = clock_timestamp()
                         WHERE tenant_id = ?
                           AND id = ?
                        """,
                fixture.tenantId(),
                booking.bookingId()
        );

        assertThat(updated).isEqualTo(1);

        // A reserva expirada não deve proteger o expediente.
        assertThat(findAll()).isEmpty();

        // A reserva expirada também não deve impedir
        // a criação de bloqueios no intervalo correspondente.
        assertThat(
                query.findConflictingBookings(
                        fixture.tenantId(),
                        fixture.professionalId(),
                        fixture.start(),
                        fixture.start().plusSeconds(3600),
                        referenceTime
                )
        ).isEmpty();

        // A consulta de disponibilidade não deve alterar
        // o estado persistido da reserva.
        String persistedStatus = jdbc.queryForObject(
                """
                        SELECT status
                          FROM appointments
                         WHERE tenant_id = ?
                           AND id = ?
                        """,
                String.class,
                fixture.tenantId(),
                booking.bookingId()
        );

        assertThat(persistedStatus)
                .isEqualTo("PENDING_CONFIRMATION");
    }

    // =====================================================
    // ISOLAMENTO MULTI-TENANT
    // =====================================================

    @Test
    void shouldNotReturnBookingFromAnotherTenant()
            throws Exception {

        Fixture anotherTenant = createFixture();

        PublicBookingFixture anotherBooking =
                createPublicBooking(anotherTenant);

        assertThat(findAll())
                .extracting(ProtectedBooking::bookingId)
                .containsExactly(booking.bookingId())
                .doesNotContain(anotherBooking.bookingId());

        assertThat(
                query.findActiveBookings(
                        anotherTenant.tenantId(),
                        null,
                        referenceTime
                )
        ).extracting(ProtectedBooking::bookingId)
                .containsExactly(anotherBooking.bookingId());
    }

    @Test
    void shouldReturnEmptyForUnknownTenant() {

        assertThat(
                query.findActiveBookings(
                        UUID.randomUUID(),
                        null,
                        referenceTime
                )
        ).isEmpty();
    }

    @Test
    void shouldFilterByProfessional() {

        assertThat(
                query.findActiveBookings(
                        fixture.tenantId(),
                        fixture.professionalId(),
                        referenceTime
                )
        ).extracting(ProtectedBooking::bookingId)
                .containsExactly(booking.bookingId());
    }

    @Test
    void shouldExcludeUnknownProfessional() {

        assertThat(
                query.findActiveBookings(
                        fixture.tenantId(),
                        UUID.randomUUID(),
                        referenceTime
                )
        ).isEmpty();
    }

    @Test
    void shouldExcludeProfessionalFromAnotherTenant() {

        Fixture anotherTenant = createFixture();

        assertThat(
                query.findActiveBookings(
                        fixture.tenantId(),
                        anotherTenant.professionalId(),
                        referenceTime
                )
        ).isEmpty();
    }

    // =====================================================
    // INTERVALOS TEMPORAIS
    // =====================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "CONFIRMED",
            "COMPLETED"
    })
    void shouldIncludeBookingAlreadyInProgress(String status) {

        setStatus(status);

        Instant duringBooking =
                fixture.start().plusSeconds(1800);

        assertThat(
                query.findActiveBookings(
                        fixture.tenantId(),
                        null,
                        duringBooking
                )
        ).extracting(ProtectedBooking::bookingId)
                .containsExactly(booking.bookingId());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "CONFIRMED",
            "COMPLETED"
    })
    void shouldExcludeBookingAfterOccupiedEnd(String status) {

        setStatus(status);

        Instant occupiedEnd = findAll()
                .getFirst()
                .occupiedEnd();

        assertThat(
                query.findActiveBookings(
                        fixture.tenantId(),
                        null,
                        occupiedEnd.plusSeconds(1)
                )
        ).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "CONFIRMED",
            "COMPLETED"
    })
    void shouldExcludeBookingEndingExactlyAtReferenceTime(
            String status
    ) {

        setStatus(status);

        Instant occupiedEnd = findAll()
                .getFirst()
                .occupiedEnd();

        assertThat(
                query.findActiveBookings(
                        fixture.tenantId(),
                        null,
                        occupiedEnd
                )
        ).isEmpty();
    }

    @Test
    void shouldIncludeBookingBeyondNinetyDays() {

        setStatus("CONFIRMED");

        int updated = jdbc.update("""
                        UPDATE appointments
                           SET start_at = start_at + INTERVAL '120 days',
                               end_at = end_at + INTERVAL '120 days',
                               occupied_start_at =
                                   occupied_start_at + INTERVAL '120 days',
                               occupied_end_at =
                                   occupied_end_at + INTERVAL '120 days',
                               updated_at = clock_timestamp()
                         WHERE tenant_id = ?
                           AND id = ?
                        """,
                fixture.tenantId(),
                booking.bookingId()
        );

        assertThat(updated).isEqualTo(1);

        assertThat(findAll())
                .singleElement()
                .satisfies(result -> {

                    assertThat(result.bookingId())
                            .isEqualTo(booking.bookingId());

                    assertThat(result.occupiedStart())
                            .isAfter(
                                    referenceTime.plus(
                                            90,
                                            ChronoUnit.DAYS
                                    )
                            );
                });
    }

    // =====================================================
    // BUFFERS PERSISTIDOS
    // =====================================================

    @Test
    void shouldReturnPersistedOccupiedInterval() {

        Instant expectedStart =
                fixture.start().minusSeconds(900);

        Instant expectedEnd =
                fixture.start().plusSeconds(4500);

        int updated = jdbc.update("""
                        UPDATE appointments
                           SET buffer_before_minutes_snapshot = 15,
                               buffer_after_minutes_snapshot = 15,
                               occupied_start_at = ?,
                               occupied_end_at = ?,
                               updated_at = clock_timestamp()
                         WHERE tenant_id = ?
                           AND id = ?
                        """,
                Timestamp.from(expectedStart),
                Timestamp.from(expectedEnd),
                fixture.tenantId(),
                booking.bookingId()
        );

        assertThat(updated).isEqualTo(1);

        assertThat(findAll())
                .singleElement()
                .satisfies(result -> {

                    assertThat(result.bookingId())
                            .isEqualTo(booking.bookingId());

                    assertThat(result.tenantId())
                            .isEqualTo(fixture.tenantId());

                    assertThat(result.professionalId())
                            .isEqualTo(fixture.professionalId());

                    assertThat(result.occupiedStart())
                            .isEqualTo(expectedStart);

                    assertThat(result.occupiedEnd())
                            .isEqualTo(expectedEnd);
                });
    }

    @Test
    void shouldProtectCompletedBookingDuringBufferAfter() {

        Instant serviceEnd =
                fixture.start().plusSeconds(3600);

        Instant occupiedEnd =
                serviceEnd.plusSeconds(1800);

        int updated = jdbc.update("""
                        UPDATE appointments
                           SET status = 'COMPLETED',
                               buffer_after_minutes_snapshot = 30,
                               occupied_end_at = ?,
                               updated_at = clock_timestamp()
                         WHERE tenant_id = ?
                           AND id = ?
                        """,
                Timestamp.from(occupiedEnd),
                fixture.tenantId(),
                booking.bookingId()
        );

        assertThat(updated).isEqualTo(1);

        Instant duringBuffer =
                serviceEnd.plusSeconds(900);

        assertThat(
                query.findActiveBookings(
                        fixture.tenantId(),
                        fixture.professionalId(),
                        duringBuffer
                )
        ).singleElement()
                .satisfies(result -> {

                    assertThat(result.bookingId())
                            .isEqualTo(booking.bookingId());

                    assertThat(result.occupiedEnd())
                            .isEqualTo(occupiedEnd);
                });
    }

    @Test
    void shouldFindConflictWithCompletedBookingBufferAfter() {

        Instant serviceEnd =
                fixture.start().plusSeconds(3600);

        Instant occupiedEnd =
                serviceEnd.plusSeconds(1800);

        int updated = jdbc.update("""
                        UPDATE appointments
                           SET status = 'COMPLETED',
                               buffer_after_minutes_snapshot = 30,
                               occupied_end_at = ?,
                               updated_at = clock_timestamp()
                         WHERE tenant_id = ?
                           AND id = ?
                        """,
                Timestamp.from(occupiedEnd),
                fixture.tenantId(),
                booking.bookingId()
        );

        assertThat(updated).isEqualTo(1);

        Instant blockStart =
                serviceEnd.plusSeconds(300);

        Instant blockEnd =
                serviceEnd.plusSeconds(1200);

        assertThat(
                query.findConflictingBookings(
                        fixture.tenantId(),
                        fixture.professionalId(),
                        blockStart,
                        blockEnd,
                        serviceEnd
                )
        ).extracting(ProtectedBooking::bookingId)
                .containsExactly(booking.bookingId());
    }

    @Test
    void shouldNotFindConflictAfterCompletedBookingBuffer() {

        Instant serviceEnd =
                fixture.start().plusSeconds(3600);

        Instant occupiedEnd =
                serviceEnd.plusSeconds(1800);

        int updated = jdbc.update("""
                        UPDATE appointments
                           SET status = 'COMPLETED',
                               buffer_after_minutes_snapshot = 30,
                               occupied_end_at = ?,
                               updated_at = clock_timestamp()
                         WHERE tenant_id = ?
                           AND id = ?
                        """,
                Timestamp.from(occupiedEnd),
                fixture.tenantId(),
                booking.bookingId()
        );

        assertThat(updated).isEqualTo(1);

        assertThat(
                query.findConflictingBookings(
                        fixture.tenantId(),
                        fixture.professionalId(),
                        occupiedEnd,
                        occupiedEnd.plusSeconds(1800),
                        serviceEnd
                )
        ).isEmpty();
    }

    // =====================================================
    // ORDENAÇÃO
    // =====================================================

    @Test
    void shouldReturnBookingsOrderedByOccupiedStart()
            throws Exception {

        Fixture earlierFixture = new Fixture(
                fixture.tenantId(),
                fixture.slug(),
                fixture.serviceId(),
                fixture.professionalId(),
                fixture.start().minusSeconds(7200)
        );

        PublicBookingFixture earlierBooking =
                createPublicBooking(earlierFixture);

        assertThat(findAll())
                .extracting(ProtectedBooking::bookingId)
                .containsExactly(
                        earlierBooking.bookingId(),
                        booking.bookingId()
                );
    }

    // =====================================================
    // SUPORTE
    // =====================================================

    private List<ProtectedBooking> findAll() {

        return query.findActiveBookings(
                fixture.tenantId(),
                null,
                referenceTime
        );
    }

    private void setStatus(String status) {

        int updated = jdbc.update("""
                        UPDATE appointments
                           SET status = ?,
                               updated_at = clock_timestamp()
                         WHERE tenant_id = ?
                           AND id = ?
                        """,
                status,
                fixture.tenantId(),
                booking.bookingId()
        );

        assertThat(updated).isEqualTo(1);
    }
}
