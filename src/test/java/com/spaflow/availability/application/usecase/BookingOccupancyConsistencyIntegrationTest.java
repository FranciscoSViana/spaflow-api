package com.spaflow.availability.application.usecase;

import com.spaflow.availability.application.port.out.BookingOccupancyPort;
import com.spaflow.booking.application.usecase.ConfirmBookingUseCase;
import com.spaflow.booking.support.PublicBookingIntegrationTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class BookingOccupancyConsistencyIntegrationTest
        extends PublicBookingIntegrationTestSupport {

    @Autowired
    private BookingOccupancyPort occupancy;

    @Autowired
    private FindAvailableSlotsUseCase findAvailableSlots;

    @Autowired
    private ConfirmBookingUseCase confirmBooking;

    private static final ZoneId ZONE =
            ZoneId.of("America/Sao_Paulo");

    // =====================================================
    // RESERVA PENDENTE VÁLIDA
    // =====================================================

    @Test
    void validPendingBookingMustOccupyInterval()
            throws Exception {

        Fixture fixture = createFixture();

        createPublicBooking(fixture);

        assertThat(
                occupancy.findOccupiedIntervals(
                        fixture.tenantId(),
                        fixture.professionalId(),
                        fixture.start().minusSeconds(3600),
                        fixture.start().plusSeconds(7200)
                )
        ).hasSize(1);

        assertThat(isAvailable(fixture)).isFalse();
    }

    // =====================================================
    // RESERVA PENDENTE VENCIDA
    // =====================================================

    @Test
    void expiredPendingBookingMustNotOccupyInterval()
            throws Exception {

        Fixture fixture = createFixture();

        var pending = createPublicBooking(fixture);

        expireDeadline(
                fixture.tenantId(),
                pending.bookingId()
        );

        assertThat(
                occupancy.findOccupiedIntervals(
                        fixture.tenantId(),
                        fixture.professionalId(),
                        fixture.start().minusSeconds(3600),
                        fixture.start().plusSeconds(7200)
                )
        ).isEmpty();

        assertThat(isAvailable(fixture)).isTrue();

        // A consulta de disponibilidade não deve
        // modificar o estado persistido.
        assertThat(
                bookingStatus(
                        fixture.tenantId(),
                        pending.bookingId()
                )
        ).isEqualTo("PENDING_CONFIRMATION");
    }

    // =====================================================
    // CONFIRMADA COM PRAZO ANTERIOR VENCIDO
    // =====================================================

    @Test
    void confirmedBookingMustOccupyIntervalEvenAfterDeadline()
            throws Exception {

        Fixture fixture = createFixture();

        var pending = createPublicBooking(fixture);

        confirmBooking.execute(
                fixture.tenantId(),
                pending.bookingId(),
                null
        );

        expireDeadline(
                fixture.tenantId(),
                pending.bookingId()
        );

        assertThat(
                occupancy.findOccupiedIntervals(
                        fixture.tenantId(),
                        fixture.professionalId(),
                        fixture.start().minusSeconds(3600),
                        fixture.start().plusSeconds(7200)
                )
        ).hasSize(1);

        assertThat(isAvailable(fixture)).isFalse();

        assertThat(
                bookingStatus(
                        fixture.tenantId(),
                        pending.bookingId()
                )
        ).isEqualTo("CONFIRMED");
    }

    // =====================================================
    // REUTILIZAÇÃO DE HORÁRIO EXPIRADO
    // =====================================================

    @Test
    void expiredPendingBookingMustAllowNewPublicBooking()
            throws Exception {

        Fixture fixture = createFixture();

        var original = createPublicBooking(fixture);

        expireDeadline(
                fixture.tenantId(),
                original.bookingId()
        );

        assertThat(isAvailable(fixture)).isTrue();

        var replacement = createPublicBooking(fixture);

        assertThat(replacement.bookingId())
                .isNotEqualTo(original.bookingId());

        assertThat(
                bookingStatus(
                        fixture.tenantId(),
                        original.bookingId()
                )
        ).isEqualTo("EXPIRED");

        assertThat(
                bookingStatus(
                        fixture.tenantId(),
                        replacement.bookingId()
                )
        ).isEqualTo("PENDING_CONFIRMATION");

        assertThat(isAvailable(fixture)).isFalse();

        Long historyCount = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                          FROM appointment_status_history
                         WHERE tenant_id = ?
                           AND appointment_id = ?
                           AND new_status = 'EXPIRED'
                        """,
                Long.class,
                fixture.tenantId(),
                original.bookingId()
        );

        assertThat(historyCount).isEqualTo(1L);
    }

    // =====================================================
    // EXCLUSÃO DO PRÓPRIO AGENDAMENTO
    // =====================================================

    @Test
    void occupancyQueryMustExcludeCurrentBooking()
            throws Exception {

        Fixture fixture = createFixture();

        var booking = createPublicBooking(fixture);

        Instant from = fixture.start()
                .minus(1, ChronoUnit.HOURS);

        Instant to = fixture.start()
                .plus(2, ChronoUnit.HOURS);

        assertThat(
                occupancy.findOccupiedIntervals(
                        fixture.tenantId(),
                        fixture.professionalId(),
                        from,
                        to
                )
        ).hasSize(1);

        assertThat(
                occupancy.findOccupiedIntervalsExcluding(
                        fixture.tenantId(),
                        fixture.professionalId(),
                        from,
                        to,
                        booking.bookingId()
                )
        ).isEmpty();
    }

    // =====================================================
    // HELPERS
    // =====================================================

    private boolean isAvailable(Fixture fixture) {

        return findAvailableSlots.execute(
                fixture.tenantId(),
                fixture.professionalId(),
                fixture.start()
                        .atZone(ZONE)
                        .toLocalDate(),
                60,
                0,
                0,
                15
        ).stream().anyMatch(
                slot -> slot.start()
                        .toInstant()
                        .equals(fixture.start())
        );
    }

    private void expireDeadline(
            UUID tenantId,
            UUID bookingId
    ) {

        int updated = jdbc.update(
                """
                        UPDATE appointments
                           SET expires_at =
                               statement_timestamp()
                               - INTERVAL '1 minute'
                         WHERE tenant_id = ?
                           AND id = ?
                        """,
                tenantId,
                bookingId
        );

        assertThat(updated).isEqualTo(1);
    }

    private String bookingStatus(
            UUID tenantId,
            UUID bookingId
    ) {

        return jdbc.queryForObject(
                """
                        SELECT status
                          FROM appointments
                         WHERE tenant_id = ?
                           AND id = ?
                        """,
                String.class,
                tenantId,
                bookingId
        );
    }
}
