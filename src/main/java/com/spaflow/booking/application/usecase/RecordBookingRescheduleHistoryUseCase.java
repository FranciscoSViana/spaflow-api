package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.port.out.BookingRescheduleHistoryRepositoryPort;
import com.spaflow.booking.domain.model.BookingRescheduleHistory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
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

        BookingRescheduleHistory history =
                new BookingRescheduleHistory(
                        UUID.randomUUID(),
                        tenantId,
                        bookingId,
                        previousStartAt,
                        previousEndAt,
                        newStartAt,
                        newEndAt,
                        changedBy,
                        reason,
                        clock.instant()
                );

        repository.save(history);
    }
}
