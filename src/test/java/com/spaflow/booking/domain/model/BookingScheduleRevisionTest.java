package com.spaflow.booking.domain.model;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class BookingScheduleRevisionTest {

    private static final Instant NOW = Instant.parse("2026-01-01T12:00:00Z");

    private static final Instant START =
            NOW.plus(7, ChronoUnit.DAYS);

    private static final Instant NEW_START =
            START.plus(2, ChronoUnit.HOURS);

    @Test
    void shouldCreateBookingWithZeroRevision() {

        Booking booking = booking(BookingStatus.CONFIRMED);

        assertEquals(0L, booking.scheduleRevision());
    }

    @Test
    void shouldIncrementRevisionWhenRescheduled() {

        Booking original = booking(BookingStatus.CONFIRMED);

        Booking updated = original.reschedule(
                NEW_START,
                NOW
        );

        assertEquals(0L, original.scheduleRevision());
        assertEquals(1L, updated.scheduleRevision());
        assertEquals(NEW_START, updated.start());
    }

    @Test
    void shouldIncrementRevisionWhenReturningToOriginalStart() {

        Booking original = booking(BookingStatus.CONFIRMED);

        Booking first = original.reschedule(
                NEW_START,
                NOW
        );

        Booking second = first.reschedule(
                START,
                NOW.plusSeconds(1)
        );

        assertEquals(original.start(), second.start());

        assertEquals(0L, original.scheduleRevision());
        assertEquals(1L, first.scheduleRevision());
        assertEquals(2L, second.scheduleRevision());

        assertNotEquals(
                original.scheduleRevision(),
                second.scheduleRevision()
        );
    }

    @Test
    void shouldPreserveRevisionWhenConfirmed() {

        Booking pending = booking(
                BookingStatus.PENDING_CONFIRMATION
        ).reschedule(NEW_START, NOW);

        Booking confirmed = pending.confirm(
                NOW.plusSeconds(1)
        );

        assertEquals(
                BookingStatus.CONFIRMED,
                confirmed.status()
        );

        assertEquals(1L, confirmed.scheduleRevision());
    }

    @Test
    void shouldPreserveRevisionWhenCancelled() {

        Booking updated = rescheduledBooking();

        Booking cancelled = updated.cancel(
                NOW.plusSeconds(1)
        );

        assertEquals(
                BookingStatus.CANCELLED,
                cancelled.status()
        );

        assertEquals(1L, cancelled.scheduleRevision());
    }

    @Test
    void shouldPreserveRevisionWhenCompleted() {

        Booking updated = rescheduledBooking();

        Booking completed = updated.complete(
                updated.end().plusSeconds(1)
        );

        assertEquals(
                BookingStatus.COMPLETED,
                completed.status()
        );

        assertEquals(1L, completed.scheduleRevision());
    }

    @Test
    void shouldPreserveRevisionWhenMarkedAsNoShow() {

        Booking updated = rescheduledBooking();

        Booking noShow = updated.markNoShow(
                updated.start().plusSeconds(900)
        );

        assertEquals(
                BookingStatus.NO_SHOW,
                noShow.status()
        );

        assertEquals(1L, noShow.scheduleRevision());
    }

    @Test
    void shouldRejectNegativeRevision() {

        assertThrows(
                IllegalArgumentException.class,
                () -> booking(
                        BookingStatus.CONFIRMED,
                        -1L
                )
        );
    }

    @Test
    void shouldRejectRevisionOverflow() {

        Booking original = booking(
                BookingStatus.CONFIRMED,
                Long.MAX_VALUE
        );

        assertThrows(
                ArithmeticException.class,
                () -> original.reschedule(
                        NEW_START,
                        NOW
                )
        );
    }

    @Test
    void shouldPreserveRevisionWhenRescheduleIsRejected() {

        Booking original = rescheduledBooking();

        assertThrows(
                IllegalArgumentException.class,
                () -> original.reschedule(
                        original.start(),
                        NOW
                )
        );

        assertEquals(1L, original.scheduleRevision());
    }

    @Test
    void shouldPreserveSnapshotsWhenIncrementingRevision() {

        Booking original = booking(BookingStatus.CONFIRMED);

        Booking updated = original.reschedule(
                NEW_START,
                NOW
        );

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
                        original.expiresAt(),
                        updated.expiresAt()
                ),
                () -> assertEquals(
                        original.createdAt(),
                        updated.createdAt()
                ),
                () -> assertEquals(
                        original.status(),
                        updated.status()
                ),
                () -> assertEquals(
                        1L,
                        updated.scheduleRevision()
                )
        );
    }

    private Booking rescheduledBooking() {

        return booking(
                BookingStatus.CONFIRMED
        ).reschedule(NEW_START, NOW);
    }

    private Booking booking(BookingStatus status) {

        return new Booking(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                START,
                START.plusSeconds(3600),
                START.minusSeconds(600),
                START.plusSeconds(4200),
                status,
                "Massagem Relaxante",
                60,
                10,
                10,
                new BigDecimal("150.00"),
                "Mensagem de teste",
                status == BookingStatus.PENDING_CONFIRMATION
                        ? NOW.plusSeconds(600)
                        : null,
                NOW,
                NOW
        );
    }

    private Booking booking(
            BookingStatus status,
            long revision
    ) {

        Booking original = booking(status);

        return new Booking(
                original.id(),
                original.tenantId(),
                original.customerId(),
                original.professionalId(),
                original.serviceId(),
                original.start(),
                original.end(),
                original.occupiedStart(),
                original.occupiedEnd(),
                original.status(),
                original.serviceNameSnapshot(),
                original.durationMinutesSnapshot(),
                original.bufferBeforeMinutesSnapshot(),
                original.bufferAfterMinutesSnapshot(),
                original.priceSnapshot(),
                original.customerMessage(),
                original.expiresAt(),
                original.createdAt(),
                original.updatedAt(),
                revision
        );
    }
}
