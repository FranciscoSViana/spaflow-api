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
public class ConfirmBookingUseCase {

    private final BookingRepositoryPort repository;

    private final DatabaseTimePort databaseTime;

    private final RecordBookingStatusHistoryUseCase historyUseCase;

    private final ScheduleLockPort scheduleLock;

    public ConfirmBookingUseCase(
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
                "Usuário responsável pela confirmação obrigatório."
        );

        BookingActor actor = BookingActor.admin(changedBy);

        // 1. Serializar operações que modificam a agenda.
        scheduleLock.acquire(tenantId);

        // 2. Bloquear a linha e consultar o seu estado atual.
        Booking booking = repository.findByIdForUpdate(
                tenantId,
                bookingId
        ).orElseThrow(
                BookingNotFoundException::new
        );

        // 3. Validar a transição de status.
        if (!booking.status().canConfirm()) {

            throw new BookingConflictException(
                    "Somente agendamentos pendentes podem ser confirmados."
            );
        }

        // 4. Consultar o relógio do PostgreSQL após os locks.
        Instant now = databaseTime.now();

        // 5. Validar o prazo de confirmação.
        if (booking.expiresAt() == null
                || !booking.expiresAt().isAfter(now)) {

            throw new BookingConflictException(
                    "O prazo de confirmação do agendamento expirou."
            );
        }

        // 6. Impedir confirmação de atendimento iniciado.
        if (!booking.start().isAfter(now)) {

            throw new BookingConflictException(
                    "Não é possível confirmar um atendimento que já começou."
            );
        }

        // 7. Executar a atualização condicional.
        // O banco realiza uma nova validação temporal.
        Instant confirmedAt = repository
                .confirmPendingIfNotExpired(
                        tenantId,
                        bookingId
                )
                .orElseThrow(
                        () -> new BookingConflictException(
                                "O agendamento foi alterado por outra operação "
                                        + "ou o prazo de confirmação expirou. "
                                        + "Consulte o status atual e tente novamente."
                        )
                );

        // 8. Registrar o histórico com o instante persistido.
        historyUseCase.executeWithActor(
                tenantId,
                bookingId,
                BookingStatus.PENDING_CONFIRMATION,
                BookingStatus.CONFIRMED,
                actor,
                null,
                confirmedAt
        );

        // 9. Retornar o estado persistido.
        return repository.findById(
                tenantId,
                bookingId
        ).orElseThrow(
                BookingNotFoundException::new
        );
    }
}
