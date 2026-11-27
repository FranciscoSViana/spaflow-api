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

    /**
     * Consulta agendamentos ativos que conflitam
     * com um intervalo de bloqueio.
     * <p>
     * professionalId nulo representa um bloqueio
     * geral do estabelecimento.
     * <p>
     * Reservas pendentes expiradas não são protegidas.
     */
    List<ProtectedBooking> findConflictingBookings(
            UUID tenantId,
            UUID professionalId,
            Instant start,
            Instant end,
            Instant referenceTime
    );
}
