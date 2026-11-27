package com.spaflow.availability.domain.model;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record ProtectedBooking(
        UUID bookingId,
        UUID tenantId,
        UUID professionalId,
        Instant occupiedStart,
        Instant occupiedEnd
) {

    public ProtectedBooking {

        Objects.requireNonNull(bookingId);
        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(professionalId);
        Objects.requireNonNull(occupiedStart);
        Objects.requireNonNull(occupiedEnd);

        if (!occupiedStart.isBefore(occupiedEnd)) {

            throw new IllegalArgumentException(
                    "Intervalo ocupado inválido."
            );
        }
    }
}
