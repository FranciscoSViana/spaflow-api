package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.port.out.BookingExpirationRepositoryPort;
import com.spaflow.booking.application.port.out.ExpiredBookingCandidate;
import com.spaflow.booking.domain.model.BookingActor;
import com.spaflow.booking.domain.model.BookingStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Service
public class ExpireProfessionalPendingBookingsUseCase {

    private static final String EXPIRATION_REASON = "Prazo de confirmação expirado automaticamente.";

    private final BookingExpirationRepositoryPort repository;

    private final RecordBookingStatusHistoryUseCase historyUseCase;

    public ExpireProfessionalPendingBookingsUseCase(
            BookingExpirationRepositoryPort repository,
            RecordBookingStatusHistoryUseCase historyUseCase
    ) {

        this.repository = Objects.requireNonNull(repository);

        this.historyUseCase =
                Objects.requireNonNull(historyUseCase);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public int execute(
            UUID tenantId,
            UUID professionalId,
            Instant occupiedStart,
            Instant occupiedEnd
    ) {

        Objects.requireNonNull(
                tenantId,
                "Tenant obrigatório."
        );

        Objects.requireNonNull(
                professionalId,
                "Profissional obrigatório."
        );

        Objects.requireNonNull(
                occupiedStart,
                "Início da ocupação obrigatório."
        );

        Objects.requireNonNull(
                occupiedEnd,
                "Fim da ocupação obrigatório."
        );

        if (!occupiedStart.isBefore(occupiedEnd)) {

            throw new IllegalArgumentException(
                    "Intervalo de ocupação inválido."
            );
        }

        List<ExpiredBookingCandidate> candidates =
                repository.findDueOverlappingForUpdate(
                        tenantId,
                        professionalId,
                        occupiedStart,
                        occupiedEnd
                );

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
