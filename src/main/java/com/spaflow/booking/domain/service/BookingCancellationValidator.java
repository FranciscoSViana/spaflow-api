package com.spaflow.booking.domain.service;

import com.spaflow.booking.domain.exception.BookingConflictException;
import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.domain.model.BookingPolicy;
import com.spaflow.booking.domain.model.BookingStatus;

import java.time.Instant;
import java.util.Objects;

public final class BookingCancellationValidator {

    private BookingCancellationValidator() {
    }

    public static void validate(
            Booking booking,
            BookingPolicy policy,
            Instant now,
            boolean bypassMinimumNotice
    ) {

        Objects.requireNonNull(booking);
        Objects.requireNonNull(policy);
        Objects.requireNonNull(now);

        if (!booking.status().canCancel()) {

            throw new BookingConflictException(
                    "O agendamento não pode ser cancelado no status atual."
            );
        }

        if (booking.status() == BookingStatus.PENDING_CONFIRMATION
                && (
                booking.expiresAt() == null
                        || !booking.expiresAt().isAfter(now)
        )) {

            throw new BookingConflictException(
                    "O prazo de confirmação do agendamento expirou."
            );
        }

        BookingPolicyValidator.validateCancellation(
                policy,
                booking.start(),
                now,
                bypassMinimumNotice
        );
    }
}
