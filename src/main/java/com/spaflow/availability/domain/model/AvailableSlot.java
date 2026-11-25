package com.spaflow.availability.domain.model;

import java.time.OffsetDateTime;
import java.util.Objects;

public record AvailableSlot(
        OffsetDateTime start,
        OffsetDateTime end
) {

    public AvailableSlot {
        Objects.requireNonNull(start, "start é obrigatório");
        Objects.requireNonNull(end, "end é obrigatório");

        if (!start.toInstant().isBefore(end.toInstant())) {
            throw new IllegalArgumentException(
                    "O início do horário deve ser anterior ao término."
            );
        }
    }
}
