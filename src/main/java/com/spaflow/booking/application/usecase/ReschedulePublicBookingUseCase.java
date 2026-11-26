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

    public ReschedulePublicBookingUseCase(
            FindPublicTenantUseCase tenantFinder,
            AuthorizePublicBookingAccessUseCase authorization,
            BookingRepositoryPort bookings,
            BookingPolicyRepositoryPort policies,
            BookingRescheduleHistoryRepositoryPort reschedules,
            BookingRescheduleService rescheduleService,
            PublicBookingRescheduleIdempotencyRepositoryPort idempotencyRepository,
            PublicBookingRescheduleFingerprintService fingerprintService,
            Clock clock, PublicBookingAccessRateLimitService rateLimit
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
    }

    @Transactional
    public Result execute(
            String slug,
            UUID bookingId,
            String rawToken,
            UUID idempotencyKey,
            Instant expectedStart,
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

        String normalizedReason = normalizeReason(reason);

        // 1. Resolver o tenant.
        UUID tenantId = tenantFinder
                .execute(slug)
                .id();

        // 2. Autorizar e bloquear a credencial.
        var credential = authorization.executeForUpdate(
                tenantId,
                bookingId,
                rawToken
        );

        rateLimit.enforceReschedule(
                tenantId,
                bookingId
        );

        // O rate limiting específico será inserido aqui,
        // antes de disponibilizar o endpoint público.

        // 3. Bloquear o agendamento.
        Booking current = bookings.findByIdForUpdate(
                tenantId,
                bookingId
        ).orElseThrow(
                BookingNotFoundException::new
        );

        Instant now = clock.instant();

        // 4. Revalidar a credencial após a espera pelos locks.
        if (!credential.isActiveAt(now)) {

            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "Credencial de agendamento inválida ou expirada."
            );
        }

        // 5. Gerar fingerprint da solicitação.
        String requestHash = fingerprintService.generate(
                tenantId,
                bookingId,
                expectedStart,
                requestedStart,
                normalizedReason
        );

        // 6. Consultar resultado idempotente.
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

        // 7. Verificar se o horário esperado continua atual.
        if (!current.start().equals(expectedStart)) {

            throw new BookingConflictException(
                    "O horário do agendamento foi alterado. "
                            + "Consulte os dados atualizados e tente novamente."
            );
        }

        // 8. Consultar política.
        BookingPolicy policy = policies
                .findByTenantId(tenantId)
                .orElseGet(BookingPolicy::defaults);

        // 9. Contabilizar alterações anteriores.
        long rescheduleCount = reschedules.countByBookingId(
                tenantId,
                bookingId
        );

        // 10. Validar regras públicas.
        BookingRescheduleValidator.validatePublic(
                current,
                policy,
                requestedStart,
                now,
                rescheduleCount
        );

        // 11. Executar reagendamento.
        Booking updated = rescheduleService.execute(
                tenantId,
                bookingId,
                current,
                requestedStart,
                now,
                BookingActor.customer(current.customerId()),
                normalizedReason
        );

        // 12. Reavaliar ações disponíveis.
        Instant resultTime = clock.instant();

        PublicBookingActions actions =
                PublicBookingActionsEvaluator.evaluate(
                        updated,
                        policy,
                        resultTime,
                        rescheduleCount + 1
                );

        // 13. Persistir resultado idempotente.
        PublicBookingRescheduleIdempotency saved =
                new PublicBookingRescheduleIdempotency(
                        tenantId,
                        bookingId,
                        idempotencyKey,
                        requestHash,
                        updated.start(),
                        updated.end(),
                        updated.status(),
                        actions.canCancel(),
                        actions.canReschedule(),
                        resultTime
                );

        idempotencyRepository.save(saved);

        // 14. Retornar resultado.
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
            PublicBookingActions actions,
            boolean replayed
    ) {
    }
}
