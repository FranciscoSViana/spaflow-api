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
public class ConfirmBookingUseCase {

    private final BookingRepositoryPort repository;

    private final Clock clock;

    private final RecordBookingStatusHistoryUseCase historyUseCase;

    private final ScheduleLockPort scheduleLock;

    public ConfirmBookingUseCase(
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

        // 1. Serializar operações que modificam a agenda.
        scheduleLock.acquire(tenantId);

        // 2. Consultar o estado atual após adquirir o lock.
        Booking booking = repository.findById(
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

        Instant now = clock.instant();

        // 4. Validar o prazo da reserva.
        if (booking.expiresAt() == null
                || !booking.expiresAt().isAfter(now)) {

            throw new BookingConflictException(
                    "O prazo de confirmação do agendamento expirou."
            );
        }

        // 5. Impedir confirmação de atendimento iniciado.
        if (!booking.start().isAfter(now)) {

            throw new BookingConflictException(
                    "Não é possível confirmar um atendimento que já começou."
            );
        }

        // 6. Executar atualização condicional no PostgreSQL.
        boolean updated = repository.confirmPendingIfNotExpired(
                tenantId,
                bookingId,
                now
        );

        if (!updated) {

            throw new BookingConflictException(
                    "O agendamento foi alterado por outra operação "
                            + "ou o prazo de confirmação expirou. "
                            + "Consulte o status atual e tente novamente."
            );
        }

        // 7. Registrar histórico na mesma transação.
        historyUseCase.execute(
                tenantId,
                bookingId,
                BookingStatus.PENDING_CONFIRMATION,
                BookingStatus.CONFIRMED,
                changedBy,
                null
        );

        // 8. Retornar o estado persistido.
        return repository.findById(
                tenantId,
                bookingId
        ).orElseThrow(
                BookingNotFoundException::new
        );
    }
}
