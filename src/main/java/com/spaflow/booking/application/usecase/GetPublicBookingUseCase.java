package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.port.out.BookingPolicyRepositoryPort;
import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.application.port.out.BookingRescheduleHistoryRepositoryPort;
import com.spaflow.booking.domain.exception.BookingNotFoundException;
import com.spaflow.booking.domain.model.BookingPolicy;
import com.spaflow.booking.domain.model.BookingStatus;
import com.spaflow.booking.domain.model.PublicBookingActions;
import com.spaflow.booking.domain.service.PublicBookingActionsEvaluator;
import com.spaflow.professional.application.port.out.ProfessionalRepositoryPort;
import com.spaflow.professional.domain.model.Professional;
import com.spaflow.tenant.application.usecase.FindPublicTenantUseCase;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

@Service
public class GetPublicBookingUseCase {

    private final FindPublicTenantUseCase tenantFinder;

    private final AuthorizePublicBookingAccessUseCase authorization;

    private final BookingRepositoryPort bookings;

    private final BookingPolicyRepositoryPort policies;

    private final BookingRescheduleHistoryRepositoryPort reschedules;

    private final ProfessionalRepositoryPort professionals;

    private final PublicBookingAccessRateLimitService rateLimit;

    private final Clock clock;

    public GetPublicBookingUseCase(
            FindPublicTenantUseCase tenantFinder,
            AuthorizePublicBookingAccessUseCase authorization,
            BookingRepositoryPort bookings,
            BookingPolicyRepositoryPort policies,
            BookingRescheduleHistoryRepositoryPort reschedules,
            ProfessionalRepositoryPort professionals,
            PublicBookingAccessRateLimitService rateLimit,
            Clock clock
    ) {
        this.tenantFinder = tenantFinder;
        this.authorization = authorization;
        this.bookings = bookings;
        this.policies = policies;
        this.reschedules = reschedules;
        this.professionals = professionals;
        this.rateLimit = rateLimit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Result execute(
            String slug,
            UUID bookingId,
            String rawToken
    ) {

        // 1. Resolver o tenant público.
        var tenant = tenantFinder.execute(slug);

        UUID tenantId = tenant.id();

        // 2. Autorizar antes de consultar os dados.
        authorization.execute(
                tenantId,
                bookingId,
                rawToken
        );

        // 3. Consumir a cota do agendamento autorizado.
        rateLimit.enforceRead(
                tenantId,
                bookingId
        );

        // 4. Consultar o agendamento.
        var booking = bookings.findById(
                tenantId,
                bookingId
        ).orElseThrow(
                BookingNotFoundException::new
        );

        // 5. Consultar o nome atual do profissional.
        String professionalName = professionals
                .findByIdAndTenantId(
                        booking.professionalId(),
                        tenantId
                )
                .map(Professional::fullName)
                .orElseThrow(() ->
                        new IllegalStateException(
                                "Profissional do agendamento não encontrado."
                        )
                );

        // 6. Consultar as políticas do estabelecimento.
        BookingPolicy policy = policies
                .findByTenantId(tenantId)
                .orElseGet(BookingPolicy::defaults);

        // 7. Contabilizar os reagendamentos.
        long rescheduleCount = reschedules.countByBookingId(
                tenantId,
                bookingId
        );

        // 8. Consultar a elegibilidade operacional atual.
        boolean operationallyEligible =
                bookings.isOperationallyEligible(
                        tenantId,
                        booking.professionalId(),
                        booking.serviceId()
                );

        Instant now = clock.instant();

        // 9. Calcular as ações permitidas.
        PublicBookingActions actions =
                PublicBookingActionsEvaluator.evaluate(
                        booking,
                        policy,
                        now,
                        rescheduleCount,
                        operationallyEligible
                );

        BookingStatus status = booking.status();

        // Representar corretamente uma confirmação expirada,
        // mesmo antes da execução do job de expiração.
        if (status == BookingStatus.PENDING_CONFIRMATION
                && booking.expiresAt() != null
                && !booking.expiresAt().isAfter(now)) {

            status = BookingStatus.EXPIRED;
        }

        return new Result(
                booking.id(),
                booking.serviceId(),
                booking.professionalId(),
                booking.serviceNameSnapshot(),
                professionalName,
                booking.start(),
                booking.end(),
                tenant.timezone().toString(),
                status,
                booking.scheduleRevision(),
                booking.priceSnapshot(),
                booking.expiresAt(),
                actions
        );
    }

    public record Result(
            UUID bookingId,
            UUID serviceId,
            UUID professionalId,
            String serviceName,
            String professionalName,
            Instant start,
            Instant end,
            String timezone,
            BookingStatus status,
            long scheduleRevision,
            BigDecimal price,
            Instant expiresAt,
            PublicBookingActions actions
    ) {
    }
}
