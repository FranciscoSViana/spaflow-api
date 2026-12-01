package com.spaflow.booking.application.port.out;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BookingExpirationRepositoryPort {

    /**
     * Seleciona reservas vencidas utilizando a referência
     * temporal da persistência.
     * <p>
     * Os candidatos devem permanecer bloqueados
     * até o encerramento da transação.
     */
    List<ExpiredBookingCandidate> findDueForUpdate(
            int limit
    );

    /**
     * Expira uma reserva somente se ela continuar
     * pendente e o seu prazo estiver efetivamente vencido.
     * <p>
     * Retorna o timestamp efetivamente persistido
     * quando a transição for realizada.
     * <p>
     * Retorna vazio quando nenhuma transição ocorrer.
     */
    Optional<Instant> expireIfDue(
            UUID tenantId,
            UUID bookingId
    );

    /**
     * Seleciona reservas vencidas de um profissional.
     */
    List<ExpiredBookingCandidate> findDueForProfessionalForUpdate(
            UUID tenantId,
            UUID professionalId,
            int limit
    );

    /**
     * Seleciona reservas vencidas que possuem
     * sobreposição com o intervalo solicitado.
     */
    List<ExpiredBookingCandidate> findDueOverlappingForUpdate(
            UUID tenantId,
            UUID professionalId,
            Instant occupiedStart,
            Instant occupiedEnd
    );
}
