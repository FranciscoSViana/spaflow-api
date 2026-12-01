package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.model.BookingPolicyOverride;
import com.spaflow.booking.application.port.out.BookingPolicyRepositoryPort;
import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.domain.exception.BookingConflictException;
import com.spaflow.booking.domain.exception.BookingNotFoundException;
import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.domain.model.BookingActor;
import com.spaflow.booking.domain.model.BookingPolicy;
import com.spaflow.booking.domain.model.BookingStatus;
import com.spaflow.booking.domain.service.BookingCancellationValidator;
import com.spaflow.shared.application.port.out.DatabaseTimePort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Service
public class CancelBookingUseCase {

    private final BookingRepositoryPort repository;

    private final DatabaseTimePort databaseTime;

    private final RecordBookingStatusHistoryUseCase historyUseCase;

    private final BookingPolicyRepositoryPort bookingPolicyRepository;

    private final RecordBookingPolicyOverrideAuditUseCase overrideAuditUseCase;

    public CancelBookingUseCase(
            BookingRepositoryPort repository,
            DatabaseTimePort databaseTime,
            RecordBookingStatusHistoryUseCase historyUseCase,
            BookingPolicyRepositoryPort bookingPolicyRepository,
            RecordBookingPolicyOverrideAuditUseCase overrideAuditUseCase
    ) {

        this.repository = Objects.requireNonNull(repository);

        this.databaseTime = Objects.requireNonNull(databaseTime);

        this.historyUseCase = Objects.requireNonNull(historyUseCase);

        this.bookingPolicyRepository = Objects.requireNonNull(bookingPolicyRepository);

        this.overrideAuditUseCase = Objects.requireNonNull(overrideAuditUseCase);
    }

    @Transactional
    public Booking execute(
            UUID tenantId,
            UUID bookingId,
            UUID changedBy
    ) {

        return execute(
                tenantId,
                bookingId,
                changedBy,
                BookingPolicyOverride.none()
        );
    }

    @Transactional
    public Booking execute(
            UUID tenantId,
            UUID bookingId,
            UUID changedBy,
            BookingPolicyOverride override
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
                "Responsável obrigatório."
        );

        Objects.requireNonNull(
                override,
                "Override obrigatório."
        );

        // Bloquear o agendamento antes da validação temporal.
        Booking booking = repository
                .findByIdForUpdate(tenantId, bookingId)
                .orElseThrow(BookingNotFoundException::new);

        BookingPolicy policy = bookingPolicyRepository
                .findByTenantId(tenantId)
                .orElseGet(BookingPolicy::defaults);

        // Consultar o relógio do banco após adquirir o bloqueio.
        Instant now = databaseTime.now();

        boolean bypassMinimumNotice = override.authorized();

        // Validação completa e compartilhada com o fluxo público.
        BookingCancellationValidator.validate(
                booking,
                policy,
                now,
                bypassMinimumNotice
        );

        int minimumNoticeHours = bypassMinimumNotice
                ? 0
                : policy.minimumCancellationNoticeHours();

        // Revalidar as condições no banco e obter o timestamp real.
        Instant cancelledAt = repository.cancelIfAllowed(
                tenantId,
                bookingId,
                booking.status(),
                minimumNoticeHours
        ).orElseThrow(() -> new BookingConflictException(
                "O agendamento não pode mais ser cancelado. " +
                        "Consulte o status atual e tente novamente."
        ));

        // Registrar explicitamente o ator administrativo.
        historyUseCase.executeWithActor(
                tenantId,
                bookingId,
                booking.status(),
                BookingStatus.CANCELLED,
                BookingActor.admin(changedBy),
                null,
                cancelledAt
        );

        // Preservar a auditoria da exceção administrativa.
        overrideAuditUseCase.execute(
                tenantId,
                bookingId,
                changedBy,
                "CANCEL",
                override
        );

        return repository.findById(
                tenantId,
                bookingId
        ).orElseThrow(BookingNotFoundException::new);
    }
}
