package com.spaflow.availability.domain.model;

import java.time.Instant;
import java.util.Objects;

public record OccupiedInterval(
        Instant start,
        Instant end
) {

    public OccupiedInterval {
        Objects.requireNonNull(start, "Início obrigatório.");
        Objects.requireNonNull(end, "Fim obrigatório.");

        if (!start.isBefore(end)) {
            throw new IllegalArgumentException(
                    "O início da ocupação deve ser anterior ao fim."
            );
        }
    }

    public boolean overlaps(
            Instant candidateStart,
            Instant candidateEnd
    ) {
        Objects.requireNonNull(candidateStart);
        Objects.requireNonNull(candidateEnd);

        return start.isBefore(candidateEnd)
                && end.isAfter(candidateStart);
    }
}
