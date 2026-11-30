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
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Service
public class MarkBookingNoShowUseCase {

    private static final Duration NO_SHOW_GRACE_PERIOD = Duration.ofMinutes(15);

    private final BookingRepositoryPort repository;

    private final Clock clock;

    private final RecordBookingStatusHistoryUseCase historyUseCase;

    private final ScheduleLockPort scheduleLock;

    public MarkBookingNoShowUseCase(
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

        // Serializar a liberação da ocupação com
        // criação, reagendamento e bloqueios.
        scheduleLock.acquire(tenantId);

        Booking booking = repository.findById(
                tenantId,
                bookingId
        ).orElseThrow(BookingNotFoundException::new);

        if (!booking.status().canMarkNoShow()) {

            throw new BookingConflictException(
                    "Somente agendamentos confirmados podem ser marcados como ausência."
            );
        }

        Instant now = clock.instant();

        Instant allowedAt = booking.start()
                .plus(NO_SHOW_GRACE_PERIOD);

        if (now.isBefore(allowedAt)) {

            throw new BookingConflictException(
                    "A ausência só pode ser registrada 15 minutos após o início do atendimento."
            );
        }

        // NO_SHOW libera a ocupação operacional,
        // preservando os dados originais do agendamento.
        boolean updated =
                repository.updateStatusIfCurrentAndTimeReached(
                        tenantId,
                        bookingId,
                        BookingStatus.CONFIRMED,
                        BookingStatus.NO_SHOW,
                        allowedAt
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
                BookingStatus.NO_SHOW,
                changedBy,
                null
        );

        return repository.findById(
                tenantId,
                bookingId
        ).orElseThrow(BookingNotFoundException::new);
    }
}
