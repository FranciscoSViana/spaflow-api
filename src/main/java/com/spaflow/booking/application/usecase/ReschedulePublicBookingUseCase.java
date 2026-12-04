package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.port.out.BookingPolicyRepositoryPort;
import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.application.port.out.BookingRescheduleHistoryRepositoryPort;
import com.spaflow.booking.application.port.out.PublicBookingRescheduleIdempotencyRepositoryPort;
import com.spaflow.booking.application.service.BookingRescheduleService;
import com.spaflow.booking.application.service.PublicBookingRescheduleFingerprintService;
import com.spaflow.booking.domain.exception.BookingConflictException;
import com.spaflow.booking.domain.exception.BookingNotFoundException;
import com.spaflow.booking.domain.model.*;
import com.spaflow.booking.domain.service.BookingRescheduleValidator;
import com.spaflow.booking.domain.service.PublicBookingActionsEvaluator;
import com.spaflow.shared.application.port.out.ScheduleLockPort;
import com.spaflow.tenant.application.usecase.FindPublicTenantUseCase;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Service
public class ReschedulePublicBookingUseCase {

    private final FindPublicTenantUseCase tenantFinder;

    private final AuthorizePublicBookingAccessUseCase authorization;

    private final BookingRepositoryPort bookings;

    private final BookingPolicyRepositoryPort policies;

    private final BookingRescheduleHistoryRepositoryPort reschedules;

    private final BookingRescheduleService rescheduleService;

    private final PublicBookingRescheduleIdempotencyRepositoryPort idempotencyRepository;

    private final PublicBookingRescheduleFingerprintService fingerprintService;

    private final Clock clock;

    private final PublicBookingAccessRateLimitService rateLimit;

    private final ScheduleLockPort scheduleLock;

    public ReschedulePublicBookingUseCase(
            FindPublicTenantUseCase tenantFinder,
            AuthorizePublicBookingAccessUseCase authorization,
            BookingRepositoryPort bookings,
            BookingPolicyRepositoryPort policies,
            BookingRescheduleHistoryRepositoryPort reschedules,
            BookingRescheduleService rescheduleService,
            PublicBookingRescheduleIdempotencyRepositoryPort idempotencyRepository,
            PublicBookingRescheduleFingerprintService fingerprintService,
            Clock clock, PublicBookingAccessRateLimitService rateLimit, ScheduleLockPort scheduleLock
    ) {

        this.tenantFinder = tenantFinder;
        this.authorization = authorization;
        this.bookings = bookings;
        this.policies = policies;
        this.reschedules = reschedules;
        this.rescheduleService = rescheduleService;
        this.idempotencyRepository = idempotencyRepository;
        this.fingerprintService = fingerprintService;
        this.clock = clock;
        this.rateLimit = rateLimit;
        this.scheduleLock = scheduleLock;
    }

    @Transactional
    public Result execute(
            String slug,
            UUID bookingId,
            String rawToken,
            UUID idempotencyKey,
            Instant expectedStart,
            long expectedScheduleRevision,
            Instant requestedStart,
            String reason
    ) {

        Objects.requireNonNull(
                bookingId,
                "Agendamento obrigatório."
        );

        Objects.requireNonNull(
                idempotencyKey,
                "Chave de idempotência obrigatória."
        );

        Objects.requireNonNull(
                expectedStart,
                "Horário original obrigatório."
        );

        Objects.requireNonNull(
                requestedStart,
                "Novo horário obrigatório."
        );

        if (expectedScheduleRevision < 0) {

            throw new IllegalArgumentException(
                    "A revisão esperada não pode ser negativa."
            );
        }

        String normalizedReason = normalizeReason(reason);

        // 1. Resolver o tenant.
        UUID tenantId = tenantFinder
                .execute(slug)
                .id();

        // 2. Autorizar preliminarmente sem bloquear a credencial.
        authorization.execute(
                tenantId,
                bookingId,
                rawToken
        );

        // 3. Consumir a cota antes de disputar o lock da agenda.
        rateLimit.enforceReschedule(
                tenantId,
                bookingId
        );

        // 4. Adquirir o lock transacional do tenant.
        scheduleLock.acquire(tenantId);

        // 5. Autorizar novamente e bloquear a credencial.
        var credential = authorization.executeForUpdate(
                tenantId,
                bookingId,
                rawToken
        );

        // 4. Bloquear o agendamento.
        Booking current = bookings.findByIdForUpdate(
                tenantId,
                bookingId
        ).orElseThrow(
                BookingNotFoundException::new
        );

        Instant now = clock.instant();

        // 5. Revalidar a credencial após a espera pelos locks.
        if (!credential.isActiveAt(now)) {

            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "Credencial de agendamento inválida ou expirada."
            );
        }

        // 6. Gerar fingerprint V2.
        String requestHash = fingerprintService.generate(
                tenantId,
                bookingId,
                expectedStart,
                expectedScheduleRevision,
                requestedStart,
                normalizedReason
        );

        // 7. Consultar resultado idempotente.
        var previous = idempotencyRepository.find(
                tenantId,
                bookingId,
                idempotencyKey
        );

        if (previous.isPresent()) {

            PublicBookingRescheduleIdempotency saved =
                    previous.get();

            if (!saved.matchesRequest(requestHash)) {

                throw new BookingConflictException(
                        "A chave de idempotência já foi utilizada "
                                + "com outros parâmetros."
                );
            }

            return toResult(saved, true);
        }

        // 8. Proteger contra intenções obsoletas e problema ABA.
        if (!current.start().equals(expectedStart)
                || current.scheduleRevision()
                != expectedScheduleRevision) {

            throw new BookingConflictException(
                    "O agendamento foi alterado por outra operação. "
                            + "Consulte os dados atualizados e tente novamente."
            );
        }

        // 9. Consultar política.
        BookingPolicy policy = policies
                .findByTenantId(tenantId)
                .orElseGet(BookingPolicy::defaults);

        // 10. Contabilizar alterações anteriores.
        long rescheduleCount = reschedules.countByBookingId(
                tenantId,
                bookingId
        );

        // 11. Validar regras públicas.
        BookingRescheduleValidator.validatePublic(
                current,
                policy,
                requestedStart,
                now,
                rescheduleCount
        );

        // 12. Executar reagendamento.
        Booking updated = rescheduleService.execute(
                tenantId,
                bookingId,
                current,
                requestedStart,
                now,
                BookingActor.customer(current.customerId()),
                normalizedReason
        );

        // 13. Reavaliar ações disponíveis.
        //
        // A elegibilidade operacional já foi validada
        // pelo BookingRescheduleService na mesma transação,
        // protegida pelo lock da agenda do tenant.
        Instant resultTime = clock.instant();

        PublicBookingActions actions =
                PublicBookingActionsEvaluator.evaluate(
                        updated,
                        policy,
                        resultTime,
                        rescheduleCount + 1,
                        true
                );

        // 14. Persistir resultado idempotente original.
        PublicBookingRescheduleIdempotency saved =
                new PublicBookingRescheduleIdempotency(
                        tenantId,
                        bookingId,
                        idempotencyKey,
                        requestHash,
                        updated.start(),
                        updated.end(),
                        updated.status(),
                        updated.scheduleRevision(),
                        actions.canCancel(),
                        actions.canReschedule(),
                        resultTime
                );

        idempotencyRepository.save(saved);

        // 15. Retornar resultado.
        return toResult(saved, false);
    }

    private Result toResult(
            PublicBookingRescheduleIdempotency saved,
            boolean replayed
    ) {

        return new Result(
                saved.bookingId(),
                saved.resultStart(),
                saved.resultEnd(),
                saved.resultStatus(),
                saved.resultScheduleRevision(),
                saved.actions(),
                replayed
        );
    }

    private String normalizeReason(String reason) {

        if (reason == null || reason.isBlank()) {

            return null;
        }

        String normalized = reason.strip();

        if (normalized.length() > 500) {

            throw new IllegalArgumentException(
                    "O motivo deve conter no máximo 500 caracteres."
            );
        }

        return normalized;
    }

    public record Result(
            UUID bookingId,
            Instant start,
            Instant end,
            BookingStatus status,
            long scheduleRevision,
            PublicBookingActions actions,
            boolean replayed
    ) {
    }
}
