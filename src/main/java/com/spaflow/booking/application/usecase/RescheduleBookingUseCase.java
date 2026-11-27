package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.model.BookingPolicyOverride;
import com.spaflow.booking.application.port.out.BookingPolicyRepositoryPort;
import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.application.service.BookingRescheduleService;
import com.spaflow.booking.domain.exception.BookingConflictException;
import com.spaflow.booking.domain.exception.BookingNotFoundException;
import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.domain.model.BookingActor;
import com.spaflow.booking.domain.model.BookingPolicy;
import com.spaflow.booking.domain.service.BookingPolicyValidator;
import com.spaflow.shared.application.port.out.ScheduleLockPort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Service
public class RescheduleBookingUseCase {

    private final BookingRepositoryPort repository;

    private final BookingPolicyRepositoryPort bookingPolicyRepository;

    private final BookingRescheduleService rescheduleService;

    private final RecordBookingPolicyOverrideAuditUseCase overrideAuditUseCase;

    private final Clock clock;

    private final ScheduleLockPort scheduleLock;

    public RescheduleBookingUseCase(
            BookingRepositoryPort repository,
            BookingPolicyRepositoryPort bookingPolicyRepository,
            BookingRescheduleService rescheduleService,
            RecordBookingPolicyOverrideAuditUseCase overrideAuditUseCase,
            Clock clock, ScheduleLockPort scheduleLock
    ) {

        this.repository = repository;
        this.bookingPolicyRepository = bookingPolicyRepository;
        this.rescheduleService = rescheduleService;
        this.overrideAuditUseCase = overrideAuditUseCase;
        this.clock = clock;
        this.scheduleLock = scheduleLock;
    }

    @Transactional
    public Booking execute(
            UUID tenantId,
            UUID bookingId,
            Instant requestedStart,
            UUID changedBy,
            String reason
    ) {

        return execute(
                tenantId,
                bookingId,
                requestedStart,
                changedBy,
                reason,
                BookingPolicyOverride.none()
        );
    }

    @Transactional
    public Booking execute(
            UUID tenantId,
            UUID bookingId,
            Instant requestedStart,
            UUID changedBy,
            String reason,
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
                requestedStart,
                "Novo horário obrigatório."
        );

        Objects.requireNonNull(
                changedBy,
                "Usuário obrigatório."
        );

        Objects.requireNonNull(
                override,
                "Política de exceção obrigatória."
        );

        if (reason != null && reason.length() > 500) {

            throw new IllegalArgumentException(
                    "O motivo deve possuir até 500 caracteres."
            );
        }

        // 1. Capturar o estado observado pela solicitação.
// Não utilizar FOR UPDATE nesta primeira leitura.
        Booking observed = repository.findById(
                tenantId,
                bookingId
        ).orElseThrow(
                BookingNotFoundException::new
        );

        // 2. Serializar as alterações da agenda.
        scheduleLock.acquire(tenantId);

        // 3. Consultar novamente o estado persistido.
        Booking current = repository.findById(
                tenantId,
                bookingId
        ).orElseThrow(
                BookingNotFoundException::new
        );

        // 4. Rejeitar alterações concorrentes.
        validateUnchangedBooking(observed, current);

        // 5. Capturar o horário após a espera pelo lock.
        Instant now = clock.instant();

        // 2. Recuperar a política do estabelecimento.
        BookingPolicy policy = bookingPolicyRepository
                .findByTenantId(tenantId)
                .orElseGet(BookingPolicy::defaults);

        // 3. Validar as regras administrativas.
        BookingPolicyValidator.validateReschedule(
                policy,
                current.start(),
                requestedStart,
                now,
                override.shouldBypassAdvanceRules()
        );

        // 4. Executar a operação compartilhada.
        Booking updated = rescheduleService.execute(
                tenantId,
                bookingId,
                current,
                requestedStart,
                now,
                BookingActor.admin(changedBy),
                reason
        );

        // 5. Auditar eventual exceção administrativa.
        overrideAuditUseCase.execute(
                tenantId,
                bookingId,
                changedBy,
                "RESCHEDULE",
                override
        );

        return updated;
    }

    private void validateUnchangedBooking(
            Booking observed,
            Booking current
    ) {

        boolean changed =
                observed.scheduleRevision()
                        != current.scheduleRevision()

                        || observed.status()
                        != current.status()

                        || !Objects.equals(
                        observed.start(),
                        current.start()
                )

                        || !Objects.equals(
                        observed.updatedAt(),
                        current.updatedAt()
                );

        if (changed) {
            throw new BookingConflictException(
                    "O agendamento foi alterado por outra operação. "
                            + "Consulte os dados atualizados e tente novamente."
            );
        }
    }
}
