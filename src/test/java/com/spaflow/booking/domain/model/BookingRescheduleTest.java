package com.spaflow.booking.domain.model;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class BookingRescheduleTest {

    private final Instant originalStart = Instant.parse("2026-11-25T13:00:00Z");

    private final Instant now = Instant.parse("2026-11-24T12:00:00Z");

    private Booking booking(BookingStatus status) {

        return new Booking(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                originalStart,
                originalStart.plusSeconds(3600),
                originalStart.minusSeconds(900),
                originalStart.plusSeconds(4500),
                status,
                "Massagem relaxante",
                60,
                15,
                15,
                new BigDecimal("150.00"),
                null,
                now.plusSeconds(1800),
                now,
                now
        );
    }

    @Test
    void shouldRescheduleConfirmedBooking() {

        Booking original = booking(
                BookingStatus.CONFIRMED
        );

        Instant newStart =
                Instant.parse("2026-11-26T14:00:00Z");

        Booking updated = original.reschedule(
                newStart,
                now
        );

        assertAll(
                () -> assertEquals(original.id(), updated.id()),
                () -> assertEquals(original.status(), updated.status()),
                () -> assertEquals(newStart, updated.start()),
                () -> assertEquals(
                        newStart.plusSeconds(3600),
                        updated.end()
                ),
                () -> assertEquals(
                        newStart.minusSeconds(900),
                        updated.occupiedStart()
                ),
                () -> assertEquals(
                        newStart.plusSeconds(4500),
                        updated.occupiedEnd()
                ),
                () -> assertEquals(
                        original.priceSnapshot(),
                        updated.priceSnapshot()
                )
        );

        assertEquals(
                original.expiresAt(),
                updated.expiresAt()
        );
    }

    @Test
    void shouldRejectCancelledBooking() {

        Booking original = booking(
                BookingStatus.CANCELLED
        );

        assertThrows(
                IllegalStateException.class,
                () -> original.reschedule(
                        Instant.parse("2026-11-26T14:00:00Z"),
                        now
                )
        );
    }

    @Test
    void shouldRejectPastSchedule() {

        Booking original = booking(
                BookingStatus.CONFIRMED
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> original.reschedule(
                        now.minusSeconds(3600),
                        now
                )
        );
    }

    @Test
    void shouldRejectSameSchedule() {

        Booking original = booking(
                BookingStatus.CONFIRMED
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> original.reschedule(
                        originalStart,
                        now
                )
        );
    }
}
