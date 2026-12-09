package com.spaflow.availability.domain.model;

import java.time.Instant;
import java.util.UUID;

public record TimeBlock(
        UUID id,
        UUID tenantId,
        UUID professionalId,
        Instant start,
        Instant end,
        String reason,
        Instant cancelledAt,
        UUID cancelledBy
) {

    public TimeBlock(
            UUID id,
            UUID tenantId,
            UUID professionalId,
            Instant start,
            Instant end,
            String reason
    ) {
        this(
                id,
                tenantId,
                professionalId,
                start,
                end,
                reason,
                null,
                null
        );
    }

    public TimeBlock {

        if (id == null || tenantId == null
                || start == null || end == null) {
            throw new IllegalArgumentException(
                    "Os campos obrigatórios do bloqueio não foram informados."
            );
        }

        if (!start.isBefore(end)) {
            throw new IllegalArgumentException(
                    "O início do bloqueio deve ser anterior ao término."
            );
        }

        if (reason != null && reason.length() > 255) {
            throw new IllegalArgumentException(
                    "O motivo deve ter no máximo 255 caracteres."
            );
        }

        if ((cancelledAt == null) != (cancelledBy == null)) {
            throw new IllegalArgumentException(
                    "Informações de cancelamento inconsistentes."
            );
        }
    }

    public boolean isCancelled() {
        return cancelledAt != null;
    }

    public boolean isEnded(Instant now) {

        if (now == null) {
            throw new IllegalArgumentException(
                    "Data de referência obrigatória."
            );
        }

        return !end.isAfter(now);
    }
}
