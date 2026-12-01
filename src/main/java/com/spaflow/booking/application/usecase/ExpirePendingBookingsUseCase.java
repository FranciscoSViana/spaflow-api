package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.port.out.BookingExpirationRepositoryPort;
import com.spaflow.booking.application.port.out.ExpiredBookingCandidate;
import com.spaflow.booking.domain.model.BookingActor;
import com.spaflow.booking.domain.model.BookingStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

@Service
public class ExpirePendingBookingsUseCase {

    private static final int MAX_BATCH_SIZE = 500;

    private static final String EXPIRATION_REASON = "Prazo de confirmação expirado automaticamente.";

    private final BookingExpirationRepositoryPort repository;

    private final RecordBookingStatusHistoryUseCase historyUseCase;

    public ExpirePendingBookingsUseCase(
            BookingExpirationRepositoryPort repository,
            RecordBookingStatusHistoryUseCase historyUseCase
    ) {

        this.repository = Objects.requireNonNull(repository);

        this.historyUseCase =
                Objects.requireNonNull(historyUseCase);
    }

    @Transactional
    public int execute(int batchSize) {

        if (batchSize < 1 || batchSize > MAX_BATCH_SIZE) {

            throw new IllegalArgumentException(
                    "O tamanho do lote deve estar entre 1 e 500."
            );
        }

        List<ExpiredBookingCandidate> candidates =
                repository.findDueForUpdate(batchSize);

        int expiredCount = 0;

        for (ExpiredBookingCandidate candidate : candidates) {

            Optional<Instant> expiredAt =
                    repository.expireIfDue(
                            candidate.tenantId(),
                            candidate.bookingId()
                    );

            if (expiredAt.isEmpty()) {
                continue;
            }

            historyUseCase.executeWithActor(
                    candidate.tenantId(),
                    candidate.bookingId(),
                    BookingStatus.PENDING_CONFIRMATION,
                    BookingStatus.EXPIRED,
                    BookingActor.system(),
                    EXPIRATION_REASON,
                    expiredAt.orElseThrow()
            );

            expiredCount++;
        }

        return expiredCount;
    }
}
