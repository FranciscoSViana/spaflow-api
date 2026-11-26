package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.port.out.BookingHistoryRepositoryPort;
import com.spaflow.booking.domain.model.BookingActor;
import com.spaflow.booking.domain.model.BookingStatus;
import com.spaflow.booking.domain.model.BookingStatusHistory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.UUID;

@Service
public class RecordBookingStatusHistoryUseCase {

    private final BookingHistoryRepositoryPort repository;
    private final Clock clock;

    public RecordBookingStatusHistoryUseCase(
            BookingHistoryRepositoryPort repository,
            Clock clock
    ) {
        this.repository = repository;
        this.clock = clock;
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
        BookingStatusHistory history = new BookingStatusHistory(
                UUID.randomUUID(),
                tenantId,
                bookingId,
                previousStatus,
                newStatus,
                changedBy,
                reason,
                clock.instant()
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

        BookingStatusHistory history =
                new BookingStatusHistory(
                        UUID.randomUUID(),
                        tenantId,
                        bookingId,
                        previousStatus,
                        newStatus,
                        actor.userId(),
                        reason,
                        clock.instant(),
                        actor.type(),
                        actor.customerId()
                );

        repository.save(history);
    }
}
