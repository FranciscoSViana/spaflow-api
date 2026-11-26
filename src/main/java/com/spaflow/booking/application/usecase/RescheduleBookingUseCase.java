package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.model.BookingPolicyOverride;
import com.spaflow.booking.application.port.out.BookingPolicyRepositoryPort;
import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.application.service.BookingRescheduleService;
import com.spaflow.booking.domain.exception.BookingNotFoundException;
import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.domain.model.BookingActor;
import com.spaflow.booking.domain.model.BookingPolicy;
import com.spaflow.booking.domain.service.BookingPolicyValidator;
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

    public RescheduleBookingUseCase(
            BookingRepositoryPort repository,
            BookingPolicyRepositoryPort bookingPolicyRepository,
            BookingRescheduleService rescheduleService,
            RecordBookingPolicyOverrideAuditUseCase overrideAuditUseCase,
            Clock clock
    ) {

        this.repository = repository;
        this.bookingPolicyRepository = bookingPolicyRepository;
        this.rescheduleService = rescheduleService;
        this.overrideAuditUseCase = overrideAuditUseCase;
        this.clock = clock;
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

        // 1. Buscar o estado atual.
        Booking current = repository.findById(
                tenantId,
                bookingId
        ).orElseThrow(
                BookingNotFoundException::new
        );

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
}
