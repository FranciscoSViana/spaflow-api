package com.spaflow.booking.application.port.out;

import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.domain.model.BookingStatus;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BookingRepositoryPort {

    Booking save(Booking booking);

    Optional<Booking> findById(
            UUID tenantId,
            UUID bookingId
    );

    boolean customerExists(
            UUID tenantId,
            UUID customerId
    );

    Optional<ServiceSnapshot> findServiceSnapshot(
            UUID tenantId,
            UUID professionalId,
            UUID serviceId
    );

    List<Booking> findAll(
            UUID tenantId,
            UUID customerId,
            UUID professionalId,
            BookingStatus status,
            Instant from,
            Instant to
    );

    boolean updateStatusIfCurrent(
            UUID tenantId,
            UUID bookingId,
            BookingStatus expectedStatus,
            BookingStatus newStatus,
            Instant updatedAt
    );

    boolean updateScheduleIfCurrent(
            UUID tenantId,
            UUID bookingId,
            BookingStatus expectedStatus,
            Instant expectedStart,
            Instant expectedUpdatedAt,
            long expectedScheduleRevision,
            Instant newStart,
            Instant newEnd,
            Instant newOccupiedStart,
            Instant newOccupiedEnd,
            Instant updatedAt
    );

    Optional<Instant> confirmPendingIfNotExpired(
            UUID tenantId,
            UUID bookingId
    );

    Optional<Instant> cancelIfAllowed(
            UUID tenantId,
            UUID bookingId,
            BookingStatus expectedStatus,
            int minimumCancellationNoticeHours
    );

    /**
     * Conclui um atendimento confirmado quando o seu
     * horário de término já foi atingido.
     * <p>
     * O chamador deve possuir uma transação ativa
     * e o bloqueio da linha do agendamento.
     *
     * @return instante da transição persistida ou
     * Optional.empty() quando não permitida.
     */
    Optional<Instant> completeIfAllowed(
            UUID tenantId,
            UUID bookingId
    );

    /**
     * Registra a ausência de um cliente quando o
     * período de tolerância já foi atingido.
     * <p>
     * O chamador deve possuir uma transação ativa
     * e o bloqueio da linha do agendamento.
     *
     * @return instante da transição persistida ou
     * Optional.empty() quando não permitida.
     */
    Optional<Instant> markNoShowIfAllowed(
            UUID tenantId,
            UUID bookingId
    );

    Optional<Booking> findByIdForUpdate(
            UUID tenantId,
            UUID bookingId
    );

    /**
     * Verifica se o profissional e o serviço permanecem
     * operacionalmente elegíveis para um reagendamento.
     *
     * A visibilidade pública não interfere nesta validação.
     *
     * A consulta não altera os snapshots comerciais
     * originalmente contratados.
     */
    boolean isOperationallyEligible(
            UUID tenantId,
            UUID professionalId,
            UUID serviceId
    );
}
