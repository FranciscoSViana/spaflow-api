package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.port.out.BookingExpirationRepositoryPort;
import com.spaflow.booking.application.port.out.ExpiredBookingCandidate;
import com.spaflow.booking.domain.model.BookingStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

@Service
public class ExpirePendingBookingsUseCase {

    private static final int MAX_BATCH_SIZE = 500;

    private final BookingExpirationRepositoryPort repository;
    private final RecordBookingStatusHistoryUseCase historyUseCase;
    private final Clock clock;

    public ExpirePendingBookingsUseCase(
            BookingExpirationRepositoryPort repository,
            RecordBookingStatusHistoryUseCase historyUseCase,
            Clock clock
    ) {
        this.repository = repository;
        this.historyUseCase = historyUseCase;
        this.clock = clock;
    }

    @Transactional
    public int execute(int batchSize) {

        if (batchSize < 1 || batchSize > MAX_BATCH_SIZE) {
            throw new IllegalArgumentException(
                    "O tamanho do lote deve estar entre 1 e 500."
            );
        }

        Instant now = clock.instant();

        List<ExpiredBookingCandidate> candidates =
                repository.findDueForUpdate(now, batchSize);

        int expiredCount = 0;

        for (ExpiredBookingCandidate candidate : candidates) {

            boolean expired = repository.expireIfDue(
                    candidate.tenantId(),
                    candidate.bookingId(),
                    now
            );

            if (!expired) {
                continue;
            }

            historyUseCase.execute(
                    candidate.tenantId(),
                    candidate.bookingId(),
                    BookingStatus.PENDING_CONFIRMATION,
                    BookingStatus.EXPIRED,
                    null,
                    "Prazo de confirmação expirado automaticamente."
            );

            expiredCount++;
        }

        return expiredCount;
    }
}
