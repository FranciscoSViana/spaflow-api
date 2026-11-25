package com.spaflow.booking.domain.service;

import com.spaflow.booking.domain.exception.BookingConflictException;
import com.spaflow.booking.domain.model.BookingPolicy;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class BookingPolicyValidatorTest {

    private final BookingPolicy policy = BookingPolicy.defaults();

    private final Instant now =
            Instant.parse("2026-11-23T12:00:00Z");

    @Test
    void shouldAcceptBookingWithinAllowedWindow() {
        Instant start = now.plus(3, ChronoUnit.HOURS);

        assertDoesNotThrow(() ->
                BookingPolicyValidator.validateBookingAdvance(
                        policy, start, now
                )
        );
    }

    @Test
    void shouldRejectBookingBeforeMinimumNotice() {
        Instant start = now.plus(30, ChronoUnit.MINUTES);

        assertThrows(BookingConflictException.class, () ->
                BookingPolicyValidator.validateBookingAdvance(
                        policy, start, now
                )
        );
    }

    @Test
    void shouldRejectBookingAfterMaximumAdvance() {
        Instant start = now.plus(61, ChronoUnit.DAYS);

        assertThrows(BookingConflictException.class, () ->
                BookingPolicyValidator.validateBookingAdvance(
                        policy, start, now
                )
        );
    }

    @Test
    void shouldAcceptExactMinimumNotice() {
        Instant start = now.plus(120, ChronoUnit.MINUTES);

        assertDoesNotThrow(() ->
                BookingPolicyValidator.validateBookingAdvance(
                        policy, start, now
                )
        );
    }

    @Test
    void shouldAcceptExactMaximumAdvance() {
        Instant start = now.plus(60, ChronoUnit.DAYS);

        assertDoesNotThrow(() ->
                BookingPolicyValidator.validateBookingAdvance(
                        policy, start, now
                )
        );
    }

    @Test
    void shouldAllowCancellationBeforeDeadline() {
        Instant start = now.plus(13, ChronoUnit.HOURS);

        assertDoesNotThrow(() ->
                BookingPolicyValidator.validateCancellation(
                        policy, start, now
                )
        );
    }

    @Test
    void shouldRejectCancellationAfterDeadline() {
        Instant start = now.plus(11, ChronoUnit.HOURS);

        assertThrows(BookingConflictException.class, () ->
                BookingPolicyValidator.validateCancellation(
                        policy, start, now
                )
        );
    }

    @Test
    void shouldAllowAdministrativeCancellationWithinMinimumNotice() {
        Instant start = now.plus(1, ChronoUnit.HOURS);

        assertDoesNotThrow(() ->
                BookingPolicyValidator.validateCancellation(
                        policy, start, now, true
                )
        );
    }

    @Test
    void shouldRejectAdministrativeCancellationAfterStart() {
        Instant start = now.minus(1, ChronoUnit.MINUTES);

        assertThrows(BookingConflictException.class, () ->
                BookingPolicyValidator.validateCancellation(
                        policy, start, now, true
                )
        );
    }
}
