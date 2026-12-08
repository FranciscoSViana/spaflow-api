package com.spaflow.booking.domain.event;

import com.spaflow.booking.domain.model.BookingStatus;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record BookingStatusChangedEvent(

        UUID tenantId,

        UUID bookingId,

        BookingStatus previousStatus,

        BookingStatus newStatus,

        Instant occurredAt

) {

    public BookingStatusChangedEvent {

        Objects.requireNonNull(
                tenantId,
                "Tenant obrigatório."
        );

        Objects.requireNonNull(
                bookingId,
                "Agendamento obrigatório."
        );

        Objects.requireNonNull(
                newStatus,
                "Novo status obrigatório."
        );

        Objects.requireNonNull(
                occurredAt,
                "Instante da transição obrigatório."
        );

        if (previousStatus == newStatus) {

            throw new IllegalArgumentException(
                    "O evento exige uma alteração efetiva de status."
            );
        }
    }

    public boolean isCreation() {

        return previousStatus == null;
    }
}
