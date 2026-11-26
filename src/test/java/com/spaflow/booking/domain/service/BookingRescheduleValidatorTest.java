package com.spaflow.booking.domain.service;

import com.spaflow.booking.domain.exception.BookingConflictException;
import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.domain.model.BookingPolicy;
import com.spaflow.booking.domain.model.BookingStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class BookingRescheduleValidatorTest {

    private static final Instant NOW = Instant.parse("2026-12-01T12:00:00Z");

    private static final Instant CURRENT_START = NOW.plus(7, ChronoUnit.DAYS);

    private static final Instant NEW_START = NOW.plus(10, ChronoUnit.DAYS);

    private Booking booking;

    private BookingPolicy policy;

    @BeforeEach
    void setUp() {

        booking = mock(Booking.class);

        policy = BookingPolicy.defaults();

        when(booking.status())
                .thenReturn(BookingStatus.CONFIRMED);

        when(booking.start())
                .thenReturn(CURRENT_START);
    }

    @Test
    void shouldAllowConfirmedBooking() {

        assertDoesNotThrow(() ->
                validate(NEW_START, 0)
        );
    }

    @Test
    void shouldAllowActivePendingBooking() {

        when(booking.status())
                .thenReturn(BookingStatus.PENDING_CONFIRMATION);

        when(booking.expiresAt())
                .thenReturn(NOW.plusSeconds(300));

        assertDoesNotThrow(() ->
                validate(NEW_START, 0)
        );
    }

    @ParameterizedTest
    @EnumSource(
            value = BookingStatus.class,
            names = {
                    "CANCELLED",
                    "COMPLETED",
                    "NO_SHOW",
                    "EXPIRED"
            }
    )
    void shouldRejectInactiveBooking(BookingStatus status) {

        when(booking.status()).thenReturn(status);

        assertThrows(
                BookingConflictException.class,
                () -> validate(NEW_START, 0)
        );
    }

    @Test
    void shouldRejectExpiredPendingBooking() {

        when(booking.status())
                .thenReturn(BookingStatus.PENDING_CONFIRMATION);

        when(booking.expiresAt())
                .thenReturn(NOW.minusSeconds(1));

        assertThrows(
                BookingConflictException.class,
                () -> validate(NEW_START, 0)
        );
    }

    @Test
    void shouldRejectPendingBookingAtExpirationBoundary() {

        when(booking.status())
                .thenReturn(BookingStatus.PENDING_CONFIRMATION);

        when(booking.expiresAt()).thenReturn(NOW);

        assertThrows(
                BookingConflictException.class,
                () -> validate(NEW_START, 0)
        );
    }

    @Test
    void shouldRejectPendingBookingWithoutExpiration() {

        when(booking.status())
                .thenReturn(BookingStatus.PENDING_CONFIRMATION);

        when(booking.expiresAt()).thenReturn(null);

        assertThrows(
                BookingConflictException.class,
                () -> validate(NEW_START, 0)
        );
    }

    @Test
    void shouldRejectAlreadyStartedBooking() {

        when(booking.start()).thenReturn(NOW);

        assertThrows(
                BookingConflictException.class,
                () -> validate(NEW_START, 0)
        );
    }

    @Test
    void shouldRejectWhenRescheduleNoticeIsViolated() {

        when(booking.start()).thenReturn(
                NOW.plus(
                        policy.minimumRescheduleNoticeHours(),
                        ChronoUnit.HOURS
                ).minusSeconds(1)
        );

        assertThrows(
                BookingConflictException.class,
                () -> validate(NEW_START, 0)
        );
    }

    @Test
    void shouldAllowExactRescheduleNoticeBoundary() {

        when(booking.start()).thenReturn(
                NOW.plus(
                        policy.minimumRescheduleNoticeHours(),
                        ChronoUnit.HOURS
                )
        );

        assertDoesNotThrow(() ->
                validate(NEW_START, 0)
        );
    }

    @Test
    void shouldRejectWhenMaximumReschedulesReached() {

        assertThrows(
                BookingConflictException.class,
                () -> validate(
                        NEW_START,
                        policy.maximumReschedulesPerBooking()
                )
        );
    }

    @Test
    void shouldAllowLastAvailableReschedule() {

        assertDoesNotThrow(() ->
                validate(
                        NEW_START,
                        policy.maximumReschedulesPerBooking() - 1
                )
        );
    }

    @Test
    void shouldRejectNegativeRescheduleCount() {

        assertThrows(
                IllegalArgumentException.class,
                () -> validate(NEW_START, -1)
        );
    }

    @Test
    void shouldRejectSameStart() {

        assertThrows(
                BookingConflictException.class,
                () -> validate(CURRENT_START, 0)
        );
    }

    @Test
    void shouldRejectPastRequestedStart() {

        assertThrows(
                BookingConflictException.class,
                () -> validate(NOW.minusSeconds(1), 0)
        );
    }

    @Test
    void shouldRejectRequestedStartBelowMinimumNotice() {

        Instant requestedStart = NOW.plus(
                policy.minimumBookingNoticeMinutes(),
                ChronoUnit.MINUTES
        ).minusSeconds(1);

        assertThrows(
                BookingConflictException.class,
                () -> validate(requestedStart, 0)
        );
    }

    @Test
    void shouldAllowExactMinimumBookingNotice() {

        Instant requestedStart = NOW.plus(
                policy.minimumBookingNoticeMinutes(),
                ChronoUnit.MINUTES
        );

        assertDoesNotThrow(() ->
                validate(requestedStart, 0)
        );
    }

    @Test
    void shouldRejectRequestedStartBeyondMaximumAdvance() {

        Instant requestedStart = NOW.plus(
                policy.maximumBookingAdvanceDays(),
                ChronoUnit.DAYS
        ).plusSeconds(1);

        assertThrows(
                BookingConflictException.class,
                () -> validate(requestedStart, 0)
        );
    }

    @Test
    void shouldAllowExactMaximumAdvanceBoundary() {

        Instant requestedStart = NOW.plus(
                policy.maximumBookingAdvanceDays(),
                ChronoUnit.DAYS
        );

        assertDoesNotThrow(() ->
                validate(requestedStart, 0)
        );
    }

    @Test
    void shouldRejectNullRequestedStart() {

        assertThrows(
                NullPointerException.class,
                () -> validate(null, 0)
        );
    }

    @Test
    void shouldValidateEligibilityWithoutRequestedStart() {

        assertDoesNotThrow(() ->
                BookingRescheduleValidator.validatePublicEligibility(
                        booking,
                        policy,
                        NOW,
                        0
                )
        );
    }

    private void validate(
            Instant requestedStart,
            long rescheduleCount
    ) {

        BookingRescheduleValidator.validatePublic(
                booking,
                policy,
                requestedStart,
                NOW,
                rescheduleCount
        );
    }
}
