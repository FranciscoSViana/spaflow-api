package com.spaflow.booking.domain.service;

import com.spaflow.booking.domain.exception.BookingConflictException;
import com.spaflow.booking.domain.model.BookingPolicy;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class BookingPolicyOverrideValidatorTest {

    private final BookingPolicy policy = BookingPolicy.defaults();

    private final Instant now =
            Instant.parse("2026-11-23T12:00:00Z");

    @Test
    void shouldAllowBookingWithinMinimumNoticeWithOverride() {
        assertDoesNotThrow(() ->
                BookingPolicyValidator.validateBookingAdvance(
                        policy,
                        now.plus(30, ChronoUnit.MINUTES),
                        now,
                        true
                )
        );
    }

    @Test
    void shouldRejectBookingWithinMinimumNoticeWithoutOverride() {
        assertThrows(
                BookingConflictException.class,
                () -> BookingPolicyValidator.validateBookingAdvance(
                        policy,
                        now.plus(30, ChronoUnit.MINUTES),
                        now,
                        false
                )
        );
    }

    @Test
    void shouldRejectBookingBeyondMaximumAdvanceEvenWithOverride() {
        assertThrows(
                BookingConflictException.class,
                () -> BookingPolicyValidator.validateBookingAdvance(
                        policy,
                        now.plus(90, ChronoUnit.DAYS),
                        now,
                        true
                )
        );
    }

    @Test
    void shouldAllowLateCancellationWithOverride() {
        assertDoesNotThrow(() ->
                BookingPolicyValidator.validateCancellation(
                        policy,
                        now.plus(2, ChronoUnit.HOURS),
                        now,
                        true
                )
        );
    }

    @Test
    void shouldRejectCancellationAfterStartEvenWithOverride() {
        assertThrows(
                BookingConflictException.class,
                () -> BookingPolicyValidator.validateCancellation(
                        policy,
                        now.minus(1, ChronoUnit.MINUTES),
                        now,
                        true
                )
        );
    }

    @Test
    void shouldAllowLateRescheduleWithOverride() {
        assertDoesNotThrow(() ->
                BookingPolicyValidator.validateReschedule(
                        policy,
                        now.plus(2, ChronoUnit.HOURS),
                        now.plus(3, ChronoUnit.HOURS),
                        now,
                        true
                )
        );
    }

    @Test
    void shouldRejectRescheduleAfterStartEvenWithOverride() {
        assertThrows(
                BookingConflictException.class,
                () -> BookingPolicyValidator.validateReschedule(
                        policy,
                        now.minus(1, ChronoUnit.HOURS),
                        now.plus(3, ChronoUnit.HOURS),
                        now,
                        true
                )
        );
    }
}
