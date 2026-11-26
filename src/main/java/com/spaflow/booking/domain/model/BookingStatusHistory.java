package com.spaflow.booking.domain.model;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record BookingStatusHistory(
        UUID id,
        UUID tenantId,
        UUID bookingId,
        BookingStatus previousStatus,
        BookingStatus newStatus,
        UUID changedBy,
        String reason,
        Instant changedAt,
        BookingActorType actorType,
        UUID actorCustomerId
) {

    public BookingStatusHistory {

        Objects.requireNonNull(id);
        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(bookingId);
        Objects.requireNonNull(newStatus);
        Objects.requireNonNull(changedAt);

        new BookingActor(
                actorType,
                changedBy,
                actorCustomerId
        );

        if (previousStatus == newStatus) {
            throw new IllegalArgumentException(
                    "O novo status deve ser diferente do anterior."
            );
        }

        if (reason != null && reason.length() > 500) {
            throw new IllegalArgumentException(
                    "O motivo deve conter no máximo 500 caracteres."
            );
        }
    }

    // Compatibilidade com os casos de uso existentes.
    public BookingStatusHistory(
            UUID id,
            UUID tenantId,
            UUID bookingId,
            BookingStatus previousStatus,
            BookingStatus newStatus,
            UUID changedBy,
            String reason,
            Instant changedAt
    ) {

        this(
                id,
                tenantId,
                bookingId,
                previousStatus,
                newStatus,
                changedBy,
                reason,
                changedAt,
                BookingActor.legacy(changedBy).type(),
                null
        );
    }

    public BookingActor actor() {

        return new BookingActor(
                actorType,
                changedBy,
                actorCustomerId
        );
    }
}
