
package com.spaflow.booking.domain.service;

import com.spaflow.booking.domain.exception.BookingConflictException;
import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.domain.model.BookingPolicy;
import com.spaflow.booking.domain.model.BookingStatus;
import com.spaflow.booking.domain.model.PublicBookingActions;

import java.time.Instant;
import java.util.Objects;

public final class PublicBookingActionsEvaluator {

    private PublicBookingActionsEvaluator() {
    }

    public static PublicBookingActions evaluate(
            Booking booking,
            BookingPolicy policy,
            Instant now,
            long rescheduleCount,
            boolean operationallyEligible
    ) {

        Objects.requireNonNull(booking);
        Objects.requireNonNull(policy);
        Objects.requireNonNull(now);

        if (rescheduleCount < 0) {

            throw new IllegalArgumentException(
                    "Quantidade de reagendamentos inválida."
            );
        }

        if (!booking.status().isActiveBooking()) {

            return PublicBookingActions.unavailable();
        }

        if (!booking.start().isAfter(now)) {

            return PublicBookingActions.unavailable();
        }

        if (booking.status() == BookingStatus.PENDING_CONFIRMATION
                && (booking.expiresAt() == null
                || !booking.expiresAt().isAfter(now))) {

            return PublicBookingActions.unavailable();
        }

        return new PublicBookingActions(

                canCancel(
                        booking,
                        policy,
                        now
                ),

                operationallyEligible && canReschedule(
                        booking,
                        policy,
                        now,
                        rescheduleCount
                )
        );
    }

    private static boolean canCancel(
            Booking booking,
            BookingPolicy policy,
            Instant now
    ) {

        try {

            BookingCancellationValidator.validate(
                    booking,
                    policy,
                    now,
                    false
            );

            return true;

        } catch (BookingConflictException exception) {

            return false;
        }
    }

    private static boolean canReschedule(
            Booking booking,
            BookingPolicy policy,
            Instant now,
            long rescheduleCount
    ) {

        try {

            BookingRescheduleValidator.validatePublicEligibility(
                    booking,
                    policy,
                    now,
                    rescheduleCount
            );

            return true;

        } catch (BookingConflictException exception) {

            return false;
        }
    }
}
