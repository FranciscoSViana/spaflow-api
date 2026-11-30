package com.spaflow.booking.domain.model;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class BookingDurationPolicyTest {

    private static final Instant NOW = Instant.parse("2026-11-22T12:00:00Z");

    private static final Instant START = Instant.parse("2026-11-25T14:00:00Z");

    private static final Instant NEW_START = START.plusSeconds(86400);

    private static final Instant EXPIRES_AT = NOW.plusSeconds(1800);

    private static final BigDecimal PRICE = new BigDecimal("150.00");

    private static final String SERVICE_NAME = "Massagem Relaxante";

    private static final String CUSTOMER_MESSAGE = "Mensagem de teste";

    private final UUID bookingId = UUID.randomUUID();

    private final UUID tenantId = UUID.randomUUID();

    private final UUID customerId = UUID.randomUUID();

    private final UUID professionalId = UUID.randomUUID();

    private final UUID serviceId = UUID.randomUUID();

    // =========================================================
    // DURAÇÕES INVÁLIDAS
    // =========================================================

    @ParameterizedTest(
            name = "Rejeitar duração inválida: {0} minutos"
    )
    @CsvSource({
            "-1",
            "0",
            "1",
            "4",
            "481",
            "960",
            "1440",
            "2147483647"
    })
    void shouldRejectInvalidDurationSnapshot(
            int durationMinutes
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> booking(
                        durationMinutes,
                        0,
                        0,
                        BookingStatus.CONFIRMED
                )
        );
    }

    // =========================================================
    // BUFFERS INVÁLIDOS
    // =========================================================

    @ParameterizedTest(
            name = "Rejeitar buffers: anterior={0}, posterior={1}"
    )
    @CsvSource({
            "-1, 0",
            "241, 0",
            "1440, 0",
            "2147483647, 0",
            "0, -1",
            "0, 241",
            "0, 1440",
            "0, 2147483647",
            "-1, -1",
            "241, 241"
    })
    void shouldRejectInvalidBufferSnapshots(
            int bufferBeforeMinutes,
            int bufferAfterMinutes
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> booking(
                        60,
                        bufferBeforeMinutes,
                        bufferAfterMinutes,
                        BookingStatus.CONFIRMED
                )
        );
    }

    // =========================================================
    // LIMITES VÁLIDOS
    // =========================================================

    @ParameterizedTest(
            name = "Aceitar duração={0}, anterior={1}, posterior={2}"
    )
    @CsvSource({
            "5, 0, 0",
            "6, 0, 0",
            "479, 0, 0",
            "480, 0, 0",
            "60, 1, 0",
            "60, 239, 0",
            "60, 240, 0",
            "60, 0, 1",
            "60, 0, 239",
            "60, 0, 240",
            "60, 240, 240",
            "5, 240, 240",
            "480, 240, 0",
            "480, 0, 240",
            "480, 240, 240"
    })
    void shouldAcceptValidDurationAndBufferSnapshots(
            int durationMinutes,
            int bufferBeforeMinutes,
            int bufferAfterMinutes
    ) {

        Booking booking = booking(
                durationMinutes,
                bufferBeforeMinutes,
                bufferAfterMinutes,
                BookingStatus.CONFIRMED
        );

        assertAll(
                () -> assertEquals(
                        durationMinutes,
                        booking.durationMinutesSnapshot()
                ),

                () -> assertEquals(
                        bufferBeforeMinutes,
                        booking.bufferBeforeMinutesSnapshot()
                ),

                () -> assertEquals(
                        bufferAfterMinutes,
                        booking.bufferAfterMinutesSnapshot()
                ),

                () -> assertEquals(
                        START,
                        booking.start()
                ),

                () -> assertEquals(
                        START.plusSeconds(
                                durationMinutes * 60L
                        ),
                        booking.end()
                ),

                () -> assertEquals(
                        START.minusSeconds(
                                bufferBeforeMinutes * 60L
                        ),
                        booking.occupiedStart()
                ),

                () -> assertEquals(
                        START.plusSeconds(
                                (
                                        (long) durationMinutes
                                                + bufferAfterMinutes
                                ) * 60L
                        ),
                        booking.occupiedEnd()
                ),

                () -> assertEquals(
                        (long) durationMinutes
                                + bufferBeforeMinutes
                                + bufferAfterMinutes,

                        Duration.between(
                                booking.occupiedStart(),
                                booking.occupiedEnd()
                        ).toMinutes()
                ),

                () -> assertEquals(
                        0L,
                        booking.scheduleRevision()
                ),

                () -> assertEquals(
                        PRICE,
                        booking.priceSnapshot()
                )
        );
    }

    // =========================================================
    // OCUPAÇÃO MÁXIMA
    // =========================================================

    @Test
    void shouldSupportMaximumCombinedOccupiedDuration() {

        Booking booking = booking(
                480,
                240,
                240,
                BookingStatus.CONFIRMED
        );

        assertAll(
                () -> assertEquals(
                        480L,
                        Duration.between(
                                booking.start(),
                                booking.end()
                        ).toMinutes()
                ),

                () -> assertEquals(
                        240L,
                        Duration.between(
                                booking.occupiedStart(),
                                booking.start()
                        ).toMinutes()
                ),

                () -> assertEquals(
                        240L,
                        Duration.between(
                                booking.end(),
                                booking.occupiedEnd()
                        ).toMinutes()
                ),

                () -> assertEquals(
                        960L,
                        Duration.between(
                                booking.occupiedStart(),
                                booking.occupiedEnd()
                        ).toMinutes()
                )
        );
    }

    // =========================================================
    // REAGENDAMENTO
    // =========================================================

    @ParameterizedTest(
            name = "Reagendar duração={0}, anterior={1}, posterior={2}"
    )
    @CsvSource({
            "5, 0, 0",
            "480, 0, 0",
            "60, 240, 0",
            "60, 0, 240",
            "60, 240, 240",
            "5, 240, 240",
            "480, 240, 240"
    })
    void shouldPreserveDurationAndBuffersWhenRescheduled(
            int durationMinutes,
            int bufferBeforeMinutes,
            int bufferAfterMinutes
    ) {

        Booking original = booking(
                durationMinutes,
                bufferBeforeMinutes,
                bufferAfterMinutes,
                BookingStatus.CONFIRMED
        );

        Instant changedAt = NOW.plusSeconds(60);

        Booking updated = original.reschedule(
                NEW_START,
                changedAt
        );

        assertAll(
                () -> assertEquals(
                        NEW_START,
                        updated.start()
                ),

                () -> assertEquals(
                        NEW_START.plusSeconds(
                                durationMinutes * 60L
                        ),
                        updated.end()
                ),

                () -> assertEquals(
                        NEW_START.minusSeconds(
                                bufferBeforeMinutes * 60L
                        ),
                        updated.occupiedStart()
                ),

                () -> assertEquals(
                        NEW_START.plusSeconds(
                                (
                                        (long) durationMinutes
                                                + bufferAfterMinutes
                                ) * 60L
                        ),
                        updated.occupiedEnd()
                ),

                () -> assertEquals(
                        durationMinutes,
                        updated.durationMinutesSnapshot()
                ),

                () -> assertEquals(
                        bufferBeforeMinutes,
                        updated.bufferBeforeMinutesSnapshot()
                ),

                () -> assertEquals(
                        bufferAfterMinutes,
                        updated.bufferAfterMinutesSnapshot()
                ),

                () -> assertEquals(
                        1L,
                        updated.scheduleRevision()
                ),

                () -> assertEquals(
                        changedAt,
                        updated.updatedAt()
                ),

                () -> assertEquals(
                        START,
                        original.start()
                ),

                () -> assertEquals(
                        0L,
                        original.scheduleRevision()
                )
        );

        assertPreservedSnapshots(original, updated);
    }

    @Test
    void shouldPreserveExpirationWhenReschedulingMaximumPendingBooking() {

        Booking original = booking(
                480,
                240,
                240,
                BookingStatus.PENDING_CONFIRMATION
        );

        Booking updated = original.reschedule(
                NEW_START,
                NOW.plusSeconds(60)
        );

        assertAll(
                () -> assertEquals(
                        BookingStatus.PENDING_CONFIRMATION,
                        updated.status()
                ),

                () -> assertEquals(
                        EXPIRES_AT,
                        updated.expiresAt()
                ),

                () -> assertEquals(
                        1L,
                        updated.scheduleRevision()
                ),

                () -> assertEquals(
                        960L,
                        Duration.between(
                                updated.occupiedStart(),
                                updated.occupiedEnd()
                        ).toMinutes()
                )
        );

        assertPreservedSnapshots(original, updated);
    }

    // =========================================================
    // TRANSIÇÕES DE STATUS
    // =========================================================

    @Test
    void shouldPreserveMaximumDurationAndBuffersWhenConfirmed() {

        Booking pending = booking(
                480,
                240,
                240,
                BookingStatus.PENDING_CONFIRMATION
        );

        Booking confirmed = pending.confirm(
                NOW.plusSeconds(60)
        );

        assertEquals(
                BookingStatus.CONFIRMED,
                confirmed.status()
        );

        assertPreservedSnapshots(pending, confirmed);

        assertPreservedSchedule(pending, confirmed);
    }

    @Test
    void shouldPreserveMaximumDurationAndBuffersWhenCancelled() {

        Booking original = booking(
                480,
                240,
                240,
                BookingStatus.CONFIRMED
        );

        Booking cancelled = original.cancel(
                NOW.plusSeconds(60)
        );

        assertEquals(
                BookingStatus.CANCELLED,
                cancelled.status()
        );

        assertPreservedSnapshots(original, cancelled);

        assertPreservedSchedule(original, cancelled);
    }

    @Test
    void shouldPreserveMaximumOccupiedIntervalWhenCompleted() {

        Booking original = booking(
                480,
                240,
                240,
                BookingStatus.CONFIRMED
        );

        Booking completed = original.complete(
                original.end().plusSeconds(1)
        );

        assertEquals(
                BookingStatus.COMPLETED,
                completed.status()
        );

        assertPreservedSnapshots(original, completed);

        assertPreservedSchedule(original, completed);

        assertEquals(
                240L,
                Duration.between(
                        completed.end(),
                        completed.occupiedEnd()
                ).toMinutes()
        );
    }

    @Test
    void shouldPreserveMaximumOccupiedIntervalWhenMarkedAsNoShow() {

        Booking original = booking(
                480,
                240,
                240,
                BookingStatus.CONFIRMED
        );

        Booking noShow = original.markNoShow(
                original.start().plusSeconds(1800)
        );

        assertEquals(
                BookingStatus.NO_SHOW,
                noShow.status()
        );

        assertPreservedSnapshots(original, noShow);

        assertPreservedSchedule(original, noShow);
    }

    // =========================================================
    // MÉTODOS AUXILIARES
    // =========================================================

    private Booking booking(
            int durationMinutes,
            int bufferBeforeMinutes,
            int bufferAfterMinutes,
            BookingStatus status
    ) {

        /*
         * Mantém os intervalos temporais estruturalmente
         * válidos mesmo quando os snapshots são inválidos.
         *
         * Dessa forma, os testes de rejeição não dependem
         * de uma falha anterior na validação dos intervalos.
         */

        Instant end = START.plusSeconds(
                Math.max(1L, durationMinutes) * 60L
        );

        Instant occupiedStart = START.minusSeconds(
                Math.max(0L, bufferBeforeMinutes) * 60L
        );

        Instant occupiedEnd = end.plusSeconds(
                Math.max(0L, bufferAfterMinutes) * 60L
        );

        return new Booking(
                bookingId,
                tenantId,
                customerId,
                professionalId,
                serviceId,
                START,
                end,
                occupiedStart,
                occupiedEnd,
                status,
                SERVICE_NAME,
                durationMinutes,
                bufferBeforeMinutes,
                bufferAfterMinutes,
                PRICE,
                CUSTOMER_MESSAGE,
                status == BookingStatus.PENDING_CONFIRMATION
                        ? EXPIRES_AT
                        : null,
                NOW,
                NOW
        );
    }

    private void assertPreservedSnapshots(
            Booking original,
            Booking updated
    ) {

        assertAll(
                () -> assertEquals(
                        original.id(),
                        updated.id()
                ),

                () -> assertEquals(
                        original.tenantId(),
                        updated.tenantId()
                ),

                () -> assertEquals(
                        original.customerId(),
                        updated.customerId()
                ),

                () -> assertEquals(
                        original.professionalId(),
                        updated.professionalId()
                ),

                () -> assertEquals(
                        original.serviceId(),
                        updated.serviceId()
                ),

                () -> assertEquals(
                        original.serviceNameSnapshot(),
                        updated.serviceNameSnapshot()
                ),

                () -> assertEquals(
                        original.durationMinutesSnapshot(),
                        updated.durationMinutesSnapshot()
                ),

                () -> assertEquals(
                        original.bufferBeforeMinutesSnapshot(),
                        updated.bufferBeforeMinutesSnapshot()
                ),

                () -> assertEquals(
                        original.bufferAfterMinutesSnapshot(),
                        updated.bufferAfterMinutesSnapshot()
                ),

                () -> assertEquals(
                        original.priceSnapshot(),
                        updated.priceSnapshot()
                ),

                () -> assertEquals(
                        original.customerMessage(),
                        updated.customerMessage()
                ),

                () -> assertEquals(
                        original.createdAt(),
                        updated.createdAt()
                )
        );
    }

    private void assertPreservedSchedule(
            Booking original,
            Booking updated
    ) {

        assertAll(
                () -> assertEquals(
                        original.start(),
                        updated.start()
                ),

                () -> assertEquals(
                        original.end(),
                        updated.end()
                ),

                () -> assertEquals(
                        original.occupiedStart(),
                        updated.occupiedStart()
                ),

                () -> assertEquals(
                        original.occupiedEnd(),
                        updated.occupiedEnd()
                ),

                () -> assertEquals(
                        original.scheduleRevision(),
                        updated.scheduleRevision()
                )
        );
    }
}
