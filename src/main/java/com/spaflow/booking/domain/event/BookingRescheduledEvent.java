package com.spaflow.booking.domain.event;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record BookingRescheduledEvent(

        UUID tenantId,

        UUID bookingId,

        Instant previousStartAt,

        Instant previousEndAt,

        Instant newStartAt,

        Instant newEndAt,

        Instant occurredAt

) {

    public BookingRescheduledEvent {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(bookingId);
        Objects.requireNonNull(previousStartAt);
        Objects.requireNonNull(previousEndAt);
        Objects.requireNonNull(newStartAt);
        Objects.requireNonNull(newEndAt);
        Objects.requireNonNull(occurredAt);

        if (!previousEndAt.isAfter(previousStartAt)) {

            throw new IllegalArgumentException(
                    "Intervalo anterior inválido."
            );
        }

        if (!newEndAt.isAfter(newStartAt)) {

            throw new IllegalArgumentException(
                    "Novo intervalo inválido."
            );
        }

        if (previousStartAt.equals(newStartAt)
                && previousEndAt.equals(newEndAt)) {

            throw new IllegalArgumentException(
                    "O evento exige uma alteração efetiva de horário."
            );
        }
    }
}
