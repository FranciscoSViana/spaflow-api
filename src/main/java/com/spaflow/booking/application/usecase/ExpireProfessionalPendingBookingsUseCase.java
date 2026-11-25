package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.port.out.BookingExpirationRepositoryPort;
import com.spaflow.booking.application.port.out.ExpiredBookingCandidate;
import com.spaflow.booking.domain.model.BookingStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
public class ExpireProfessionalPendingBookingsUseCase {

    private static final int BATCH_SIZE = 500;

    private final BookingExpirationRepositoryPort repository;
    private final RecordBookingStatusHistoryUseCase historyUseCase;
    private final Clock clock;

    public ExpireProfessionalPendingBookingsUseCase(
            BookingExpirationRepositoryPort repository,
            RecordBookingStatusHistoryUseCase historyUseCase,
            Clock clock
    ) {
        this.repository = repository;
        this.historyUseCase = historyUseCase;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public int execute(
            UUID tenantId,
            UUID professionalId,
            Instant occupiedStart,
            Instant occupiedEnd
    ) {
        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(professionalId);
        Objects.requireNonNull(occupiedStart);
        Objects.requireNonNull(occupiedEnd);

        if (!occupiedStart.isBefore(occupiedEnd)) {
            throw new IllegalArgumentException(
                    "Intervalo de ocupação inválido."
            );
        }

        Instant now = clock.instant();

        List<ExpiredBookingCandidate> candidates =
                repository.findDueOverlappingForUpdate(
                        tenantId,
                        professionalId,
                        occupiedStart,
                        occupiedEnd
                );

        int expiredCount = 0;

        for (ExpiredBookingCandidate candidate : candidates) {

            boolean updated = repository.expireIfDue(
                    candidate.tenantId(),
                    candidate.bookingId(),
                    now
            );

            if (!updated) {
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
