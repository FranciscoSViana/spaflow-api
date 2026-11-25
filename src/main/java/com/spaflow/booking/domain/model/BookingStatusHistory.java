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
        Instant changedAt
) {

    public BookingStatusHistory {
        Objects.requireNonNull(id, "ID do histórico obrigatório.");
        Objects.requireNonNull(tenantId, "Tenant obrigatório.");
        Objects.requireNonNull(bookingId, "Agendamento obrigatório.");
        Objects.requireNonNull(newStatus, "Novo status obrigatório.");
        Objects.requireNonNull(changedAt, "Data da alteração obrigatória.");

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
}
