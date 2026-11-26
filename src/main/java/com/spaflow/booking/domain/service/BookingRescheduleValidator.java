package com.spaflow.booking.domain.service;

import com.spaflow.booking.domain.exception.BookingConflictException;
import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.domain.model.BookingPolicy;
import com.spaflow.booking.domain.model.BookingStatus;

import java.time.Instant;
import java.util.Objects;

public final class BookingRescheduleValidator {

    private BookingRescheduleValidator() {
    }

    /**
     * Valida se o agendamento pode ser reagendado
     * pelo próprio cliente.
     */
    public static void validatePublicEligibility(
            Booking booking,
            BookingPolicy policy,
            Instant now,
            long rescheduleCount
    ) {

        Objects.requireNonNull(booking, "Agendamento obrigatório.");
        Objects.requireNonNull(policy, "Política obrigatória.");
        Objects.requireNonNull(now, "Data atual obrigatória.");

        if (rescheduleCount < 0) {
            throw new IllegalArgumentException(
                    "Quantidade de reagendamentos inválida."
            );
        }

        if (!booking.status().occupiesSchedule()) {
            throw new BookingConflictException(
                    "O status atual não permite reagendamento."
            );
        }

        if (booking.status() == BookingStatus.PENDING_CONFIRMATION
                && (booking.expiresAt() == null
                || !booking.expiresAt().isAfter(now))) {

            throw new BookingConflictException(
                    "O prazo de confirmação do agendamento expirou."
            );
        }

        BookingPolicyValidator.validateRescheduleNotice(
                policy,
                booking.start(),
                now,
                false
        );

        if (rescheduleCount >= policy.maximumReschedulesPerBooking()) {

            throw new BookingConflictException(
                    "O limite de reagendamentos foi atingido."
            );
        }
    }

    /**
     * Valida a elegibilidade e o novo horário solicitado.
     */
    public static void validatePublic(
            Booking booking,
            BookingPolicy policy,
            Instant requestedStart,
            Instant now,
            long rescheduleCount
    ) {

        Objects.requireNonNull(
                requestedStart,
                "Novo horário obrigatório."
        );

        validatePublicEligibility(
                booking,
                policy,
                now,
                rescheduleCount
        );

        if (booking.start().equals(requestedStart)) {

            throw new BookingConflictException(
                    "O novo horário deve ser diferente do atual."
            );
        }

        BookingPolicyValidator.validateBookingAdvance(
                policy,
                requestedStart,
                now
        );
    }
}
