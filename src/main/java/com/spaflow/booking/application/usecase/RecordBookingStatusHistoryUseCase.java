package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.port.out.BookingHistoryRepositoryPort;
import com.spaflow.booking.domain.model.BookingActor;
import com.spaflow.booking.domain.model.BookingStatus;
import com.spaflow.booking.domain.model.BookingStatusHistory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Service
public class RecordBookingStatusHistoryUseCase {

    private final BookingHistoryRepositoryPort repository;

    private final Clock clock;

    public RecordBookingStatusHistoryUseCase(
            BookingHistoryRepositoryPort repository,
            Clock clock
    ) {
        this.repository = Objects.requireNonNull(repository);
        this.clock = Objects.requireNonNull(clock);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void execute(
            UUID tenantId,
            UUID bookingId,
            BookingStatus previousStatus,
            BookingStatus newStatus,
            UUID changedBy,
            String reason
    ) {

        execute(
                tenantId,
                bookingId,
                previousStatus,
                newStatus,
                changedBy,
                reason,
                clock.instant()
        );
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void execute(
            UUID tenantId,
            UUID bookingId,
            BookingStatus previousStatus,
            BookingStatus newStatus,
            UUID changedBy,
            String reason,
            Instant occurredAt
    ) {

        Objects.requireNonNull(
                occurredAt,
                "Instante da transição obrigatório."
        );

        BookingStatusHistory history =
                new BookingStatusHistory(
                        UUID.randomUUID(),
                        tenantId,
                        bookingId,
                        previousStatus,
                        newStatus,
                        changedBy,
                        reason,
                        occurredAt
                );

        repository.save(history);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void executeWithActor(
            UUID tenantId,
            UUID bookingId,
            BookingStatus previousStatus,
            BookingStatus newStatus,
            BookingActor actor,
            String reason
    ) {

        executeWithActor(
                tenantId,
                bookingId,
                previousStatus,
                newStatus,
                actor,
                reason,
                clock.instant()
        );
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void executeWithActor(
            UUID tenantId,
            UUID bookingId,
            BookingStatus previousStatus,
            BookingStatus newStatus,
            BookingActor actor,
            String reason,
            Instant occurredAt
    ) {

        Objects.requireNonNull(
                actor,
                "Ator obrigatório."
        );

        Objects.requireNonNull(
                occurredAt,
                "Instante da transição obrigatório."
        );

        BookingStatusHistory history =
                new BookingStatusHistory(
                        UUID.randomUUID(),
                        tenantId,
                        bookingId,
                        previousStatus,
                        newStatus,
                        actor.userId(),
                        reason,
                        occurredAt,
                        actor.type(),
                        actor.customerId()
                );

        repository.save(history);
    }
}
