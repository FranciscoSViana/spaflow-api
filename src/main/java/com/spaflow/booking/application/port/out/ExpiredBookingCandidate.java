package com.spaflow.booking.application.port.out;

import java.util.Objects;
import java.util.UUID;

public record ExpiredBookingCandidate(
        UUID tenantId,
        UUID bookingId
) {
    public ExpiredBookingCandidate {
        Objects.requireNonNull(tenantId, "Tenant obrigatório.");
        Objects.requireNonNull(bookingId, "Agendamento obrigatório.");
    }
}
