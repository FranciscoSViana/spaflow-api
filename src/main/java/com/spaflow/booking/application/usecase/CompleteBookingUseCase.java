package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.domain.exception.BookingConflictException;
import com.spaflow.booking.domain.exception.BookingNotFoundException;
import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.domain.model.BookingActor;
import com.spaflow.booking.domain.model.BookingStatus;
import com.spaflow.shared.application.port.out.DatabaseTimePort;
import com.spaflow.shared.application.port.out.ScheduleLockPort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Service
public class CompleteBookingUseCase {

    private final BookingRepositoryPort repository;

    private final DatabaseTimePort databaseTime;

    private final RecordBookingStatusHistoryUseCase historyUseCase;

    private final ScheduleLockPort scheduleLock;

    public CompleteBookingUseCase(
            BookingRepositoryPort repository,
            DatabaseTimePort databaseTime,
            RecordBookingStatusHistoryUseCase historyUseCase,
            ScheduleLockPort scheduleLock
    ) {

        this.repository = Objects.requireNonNull(repository);

        this.databaseTime = Objects.requireNonNull(databaseTime);

        this.historyUseCase = Objects.requireNonNull(historyUseCase);

        this.scheduleLock = Objects.requireNonNull(scheduleLock);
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

        Objects.requireNonNull(
                changedBy,
                "Administrador responsável obrigatório."
        );

        // Serialize operações que modificam a agenda.
        scheduleLock.acquire(tenantId);

        // Obtém o estado atual e bloqueia a linha
        // até o encerramento da transação.
        Booking booking = repository.findByIdForUpdate(
                tenantId,
                bookingId
        ).orElseThrow(BookingNotFoundException::new);

        if (!booking.status().canComplete()) {

            throw new BookingConflictException(
                    "Somente agendamentos confirmados podem ser concluídos."
            );
        }

        // Consulta o horário autoritativo somente
        // após adquirir os bloqueios necessários.
        Instant now = databaseTime.now();

        if (now.isBefore(booking.end())) {

            throw new BookingConflictException(
                    "O atendimento só pode ser concluído após seu horário de término."
            );
        }

        // O PostgreSQL revalida o status e a
        // fronteira temporal durante a atualização.
        Instant completedAt = repository.completeIfAllowed(
                tenantId,
                bookingId
        ).orElseThrow(() ->
                new BookingConflictException(
                        "O agendamento foi modificado por outra operação."
                )
        );

        // O histórico utiliza exatamente o instante
        // retornado pela atualização persistida.
        historyUseCase.executeWithActor(
                tenantId,
                bookingId,
                booking.status(),
                BookingStatus.COMPLETED,
                BookingActor.admin(changedBy),
                null,
                completedAt
        );

        return repository.findById(
                tenantId,
                bookingId
        ).orElseThrow(BookingNotFoundException::new);
    }
}
