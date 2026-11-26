package com.spaflow.booking.domain.service;

import com.spaflow.booking.domain.exception.BookingConflictException;
import com.spaflow.booking.domain.model.BookingPolicy;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

public final class BookingPolicyValidator {

    private BookingPolicyValidator() {
    }

    public static void validateBookingAdvance(
            BookingPolicy policy,
            Instant requestedStart,
            Instant now
    ) {
        validateBookingAdvance(policy, requestedStart, now, false);
    }

    public static void validateCancellation(
            BookingPolicy policy,
            Instant bookingStart,
            Instant now
    ) {
        validateCancellation(policy, bookingStart, now, false);
    }

    public static void validateReschedule(
            BookingPolicy policy,
            Instant currentStart,
            Instant requestedStart,
            Instant now
    ) {
        validateReschedule(
                policy,
                currentStart,
                requestedStart,
                now,
                false
        );
    }

    public static void validateBookingAdvance(
            BookingPolicy policy,
            Instant requestedStart,
            Instant now,
            boolean bypassMinimumNotice
    ) {
        Objects.requireNonNull(policy);
        Objects.requireNonNull(requestedStart);
        Objects.requireNonNull(now);

        if (!requestedStart.isAfter(now)) {
            throw new BookingConflictException(
                    "Não é permitido agendar horários passados."
            );
        }

        if (!bypassMinimumNotice) {
            Instant minimumStart = now.plus(
                    policy.minimumBookingNoticeMinutes(),
                    ChronoUnit.MINUTES
            );

            if (requestedStart.isBefore(minimumStart)) {
                throw new BookingConflictException(
                        "O agendamento não respeita a antecedência mínima."
                );
            }
        }

        Instant maximumStart = now.plus(
                policy.maximumBookingAdvanceDays(),
                ChronoUnit.DAYS
        );

        if (requestedStart.isAfter(maximumStart)) {
            throw new BookingConflictException(
                    "O agendamento ultrapassa a antecedência máxima."
            );
        }
    }


    public static void validateCancellation(
            BookingPolicy policy,
            Instant bookingStart,
            Instant now,
            boolean bypassMinimumNotice
    ) {
        Objects.requireNonNull(policy);
        Objects.requireNonNull(bookingStart);
        Objects.requireNonNull(now);

        if (!bookingStart.isAfter(now)) {
            throw new BookingConflictException(
                    "Não é possível cancelar um atendimento já iniciado."
            );
        }

        if (!bypassMinimumNotice) {
            Instant deadline = bookingStart.minus(
                    policy.minimumCancellationNoticeHours(),
                    ChronoUnit.HOURS
            );

            if (now.isAfter(deadline)) {
                throw new BookingConflictException(
                        "O prazo mínimo para cancelamento foi ultrapassado."
                );
            }
        }
    }

    public static void validateReschedule(
            BookingPolicy policy,
            Instant currentStart,
            Instant requestedStart,
            Instant now,
            boolean bypassMinimumNotice
    ) {
        Objects.requireNonNull(requestedStart);

        validateRescheduleNotice(
                policy,
                currentStart,
                now,
                bypassMinimumNotice
        );

        validateBookingAdvance(
                policy,
                requestedStart,
                now,
                bypassMinimumNotice
        );
    }

    public static void validateRescheduleNotice(
            BookingPolicy policy,
            Instant currentStart,
            Instant now,
            boolean bypassMinimumNotice
    ) {
        Objects.requireNonNull(policy);
        Objects.requireNonNull(currentStart);
        Objects.requireNonNull(now);

        if (!currentStart.isAfter(now)) {
            throw new BookingConflictException(
                    "Não é possível reagendar um atendimento já iniciado."
            );
        }

        if (!bypassMinimumNotice) {

            Instant deadline = currentStart.minus(
                    policy.minimumRescheduleNoticeHours(),
                    ChronoUnit.HOURS
            );

            if (now.isAfter(deadline)) {
                throw new BookingConflictException(
                        "O prazo mínimo para reagendamento foi ultrapassado."
                );
            }
        }
    }
}
