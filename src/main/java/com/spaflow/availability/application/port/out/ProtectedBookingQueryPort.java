package com.spaflow.availability.application.port.out;

import com.spaflow.availability.domain.model.ProtectedBooking;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface ProtectedBookingQueryPort {

    /**
     * Consulta reservas que ainda ocupam a agenda.
     * <p>
     * professionalId nulo representa todos os
     * profissionais do tenant.
     * <p>
     * Inclui reservas em andamento e futuras.
     */
    List<ProtectedBooking> findActiveBookings(
            UUID tenantId,
            UUID professionalId,
            Instant referenceTime
    );
}
