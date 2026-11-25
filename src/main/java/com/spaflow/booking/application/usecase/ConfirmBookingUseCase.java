package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.domain.exception.BookingConflictException;
import com.spaflow.booking.domain.exception.BookingNotFoundException;
import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.domain.model.BookingStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Service
public class ConfirmBookingUseCase {

    private final BookingRepositoryPort repository;
    private final Clock clock;
    private final RecordBookingStatusHistoryUseCase historyUseCase;

    public ConfirmBookingUseCase(
            BookingRepositoryPort repository,
            Clock clock, RecordBookingStatusHistoryUseCase historyUseCase
    ) {
        this.repository = repository;
        this.clock = clock;
        this.historyUseCase = historyUseCase;
    }

    @Transactional
    public Booking execute(
            UUID tenantId,
            UUID bookingId,
            UUID changedBy
    ) {
        Objects.requireNonNull(tenantId, "Tenant obrigatório.");
        Objects.requireNonNull(bookingId, "Agendamento obrigatório.");

        Booking booking = repository.findById(tenantId, bookingId)
                .orElseThrow(BookingNotFoundException::new);

        if (!booking.status().canConfirm()) {
            throw new BookingConflictException(
                    "Somente agendamentos pendentes podem ser confirmados."
            );
        }

        Instant now = clock.instant();

        if (!booking.start().isAfter(now)) {
            throw new BookingConflictException(
                    "Não é possível confirmar um atendimento que já começou."
            );
        }

        boolean updated = repository.confirmPendingIfNotExpired(
                tenantId,
                bookingId,
                now
        );

        if (!updated) {
            throw new BookingConflictException(
                    "O agendamento foi alterado por outra operação. " +
                            "Consulte o status atual e tente novamente."
            );
        }

        historyUseCase.execute(
                tenantId,
                bookingId,
                BookingStatus.PENDING_CONFIRMATION,
                BookingStatus.CONFIRMED,
                changedBy,
                null
        );

        return repository.findById(tenantId, bookingId)
                .orElseThrow(BookingNotFoundException::new);
    }
}
