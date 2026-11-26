package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.port.out
        .BookingRescheduleHistoryRepositoryPort;
import com.spaflow.booking.domain.model.BookingActor;
import com.spaflow.booking.domain.model.BookingRescheduleHistory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Service
public class RecordBookingRescheduleHistoryUseCase {

    private final BookingRescheduleHistoryRepositoryPort repository;

    private final Clock clock;

    public RecordBookingRescheduleHistoryUseCase(
            BookingRescheduleHistoryRepositoryPort repository,
            Clock clock
    ) {

        this.repository = repository;
        this.clock = clock;
    }

    /**
     * Mantém compatibilidade com o fluxo administrativo.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void execute(
            UUID tenantId,
            UUID bookingId,
            Instant previousStartAt,
            Instant previousEndAt,
            Instant newStartAt,
            Instant newEndAt,
            UUID changedBy,
            String reason
    ) {

        executeWithActor(
                tenantId,
                bookingId,
                previousStartAt,
                previousEndAt,
                newStartAt,
                newEndAt,
                BookingActor.legacy(changedBy),
                reason
        );
    }

    /**
     * Registra o reagendamento com identificação
     * explícita do responsável.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void executeWithActor(
            UUID tenantId,
            UUID bookingId,
            Instant previousStartAt,
            Instant previousEndAt,
            Instant newStartAt,
            Instant newEndAt,
            BookingActor actor,
            String reason
    ) {

        Objects.requireNonNull(
                actor,
                "Ator obrigatório."
        );

        BookingRescheduleHistory history =
                new BookingRescheduleHistory(
                        UUID.randomUUID(),
                        tenantId,
                        bookingId,
                        previousStartAt,
                        previousEndAt,
                        newStartAt,
                        newEndAt,
                        actor.userId(),
                        reason,
                        clock.instant(),
                        actor.type(),
                        actor.customerId()
                );

        repository.save(history);
    }
}
