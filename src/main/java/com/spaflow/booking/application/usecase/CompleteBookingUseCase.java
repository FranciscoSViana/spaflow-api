package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.domain.exception.BookingConflictException;
import com.spaflow.booking.domain.exception.BookingNotFoundException;
import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.domain.model.BookingStatus;
import com.spaflow.shared.application.port.out.ScheduleLockPort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Service
public class CompleteBookingUseCase {

    private final BookingRepositoryPort repository;

    private final Clock clock;

    private final RecordBookingStatusHistoryUseCase historyUseCase;

    private final ScheduleLockPort scheduleLock;

    public CompleteBookingUseCase(
            BookingRepositoryPort repository,
            Clock clock,
            RecordBookingStatusHistoryUseCase historyUseCase,
            ScheduleLockPort scheduleLock
    ) {
        this.repository = repository;
        this.clock = clock;
        this.historyUseCase = historyUseCase;
        this.scheduleLock = scheduleLock;
    }

    @Transactional
    public Booking execute(
            UUID tenantId,
            UUID bookingId,
            UUID changedBy
    ) {

        Objects.requireNonNull(
                tenantId,
                "Tenant obrigatório."
        );

        Objects.requireNonNull(
                bookingId,
                "Agendamento obrigatório."
        );

        // Serializar a finalização com as demais
        // operações que modificam a agenda.
        scheduleLock.acquire(tenantId);

        Booking booking = repository.findById(
                tenantId,
                bookingId
        ).orElseThrow(BookingNotFoundException::new);

        if (!booking.status().canComplete()) {

            throw new BookingConflictException(
                    "Somente agendamentos confirmados podem ser concluídos."
            );
        }

        Instant now = clock.instant();

        if (now.isBefore(booking.end())) {

            throw new BookingConflictException(
                    "O atendimento só pode ser concluído após seu horário de término."
            );
        }

        // A conclusão altera o status comercial,
        // mas preserva o intervalo operacional.
        boolean updated =
                repository.updateStatusIfCurrentAndTimeReached(
                        tenantId,
                        bookingId,
                        BookingStatus.CONFIRMED,
                        BookingStatus.COMPLETED,
                        booking.end()
                );

        if (!updated) {

            throw new BookingConflictException(
                    "O agendamento foi modificado por outra operação."
            );
        }

        historyUseCase.execute(
                tenantId,
                bookingId,
                BookingStatus.CONFIRMED,
                BookingStatus.COMPLETED,
                changedBy,
                null
        );

        return repository.findById(
                tenantId,
                bookingId
        ).orElseThrow(BookingNotFoundException::new);
    }
}
