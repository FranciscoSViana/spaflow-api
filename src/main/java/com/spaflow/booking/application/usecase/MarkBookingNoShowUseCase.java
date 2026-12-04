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

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Service
public class MarkBookingNoShowUseCase {

    private static final Duration NO_SHOW_GRACE_PERIOD = Duration.ofMinutes(15);

    private final BookingRepositoryPort repository;

    private final DatabaseTimePort databaseTime;

    private final RecordBookingStatusHistoryUseCase historyUseCase;

    private final ScheduleLockPort scheduleLock;

    public MarkBookingNoShowUseCase(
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

        // Serializa a liberação da ocupação com
        // as demais operações da agenda.
        scheduleLock.acquire(tenantId);

        Booking booking = repository.findByIdForUpdate(
                tenantId,
                bookingId
        ).orElseThrow(BookingNotFoundException::new);

        if (!booking.status().canMarkNoShow()) {

            throw new BookingConflictException(
                    "Somente agendamentos confirmados podem ser marcados como ausência."
            );
        }

        Instant now = databaseTime.now();

        Instant allowedAt = booking.start()
                .plus(NO_SHOW_GRACE_PERIOD);

        if (now.isBefore(allowedAt)) {

            throw new BookingConflictException(
                    "A ausência só pode ser registrada 15 minutos após o início do atendimento."
            );
        }

        // Revalidação atômica da regra de negócio
        // utilizando o relógio do PostgreSQL.
        Instant markedAt = repository.markNoShowIfAllowed(
                tenantId,
                bookingId
        ).orElseThrow(() ->
                new BookingConflictException(
                        "O agendamento foi modificado por outra operação."
                )
        );

        historyUseCase.executeWithActor(
                tenantId,
                bookingId,
                booking.status(),
                BookingStatus.NO_SHOW,
                BookingActor.admin(changedBy),
                null,
                markedAt
        );

        return repository.findById(
                tenantId,
                bookingId
        ).orElseThrow(BookingNotFoundException::new);
    }
}
