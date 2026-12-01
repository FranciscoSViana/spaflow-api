package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.port.out.BookingPolicyRepositoryPort;
import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.domain.exception.BookingConflictException;
import com.spaflow.booking.domain.exception.BookingNotFoundException;
import com.spaflow.booking.domain.model.*;
import com.spaflow.booking.domain.service.BookingCancellationValidator;
import com.spaflow.shared.application.port.out.DatabaseTimePort;
import com.spaflow.tenant.application.usecase.FindPublicTenantUseCase;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Service
public class CancelPublicBookingUseCase {

    private final FindPublicTenantUseCase tenantFinder;

    private final AuthorizePublicBookingAccessUseCase authorization;

    private final BookingRepositoryPort bookings;

    private final BookingPolicyRepositoryPort policies;

    private final RecordBookingStatusHistoryUseCase history;

    private final PublicBookingAccessRateLimitService rateLimit;

    private final DatabaseTimePort databaseTime;

    public CancelPublicBookingUseCase(
            FindPublicTenantUseCase tenantFinder,
            AuthorizePublicBookingAccessUseCase authorization,
            BookingRepositoryPort bookings,
            BookingPolicyRepositoryPort policies,
            RecordBookingStatusHistoryUseCase history,
            PublicBookingAccessRateLimitService rateLimit,
            DatabaseTimePort databaseTime
    ) {

        this.tenantFinder =  Objects.requireNonNull(tenantFinder);

        this.authorization = Objects.requireNonNull(authorization);

        this.bookings = Objects.requireNonNull(bookings);

        this.policies = Objects.requireNonNull(policies);

        this.history = Objects.requireNonNull(history);

        this.rateLimit = Objects.requireNonNull(rateLimit);

        this.databaseTime = Objects.requireNonNull(databaseTime);
    }

    @Transactional
    public Result execute(
            String slug,
            UUID bookingId,
            String rawToken,
            String reason
    ) {

        String normalizedReason = normalizeReason(reason);

        UUID tenantId = tenantFinder
                .execute(slug)
                .id();

        // Preservar a ordem existente de aquisição dos bloqueios.
        var credential = authorization.executeForUpdate(
                tenantId,
                bookingId,
                rawToken
        );

        rateLimit.enforceCancel(
                tenantId,
                bookingId
        );

        Booking booking = bookings.findByIdForUpdate(
                tenantId,
                bookingId
        ).orElseThrow(
                BookingNotFoundException::new
        );

        BookingPolicy policy = policies
                .findByTenantId(tenantId)
                .orElseGet(BookingPolicy::defaults);

        // Fonte temporal autoritativa após os bloqueios.
        Instant now = databaseTime.now();

        // Revalidar a credencial após a espera pelos bloqueios.
        if (!credential.isActiveAt(now)) {

            throw unauthorized();
        }

        // Preservar a repetição idempotente.
        if (booking.status() == BookingStatus.CANCELLED) {

            return cancelled(bookingId);
        }

        // Clientes nunca podem aplicar override.
        BookingCancellationValidator.validate(
                booking,
                policy,
                now,
                false
        );

        Instant cancelledAt = bookings.cancelIfAllowed(
                tenantId,
                bookingId,
                booking.status(),
                policy.minimumCancellationNoticeHours()
        ).orElseThrow(() -> new BookingConflictException(
                "O agendamento não pode mais ser cancelado."
        ));

        // Garantir que a credencial ainda era válida no instante
        // efetivamente utilizado pela transição SQL.
        if (!credential.isActiveAt(cancelledAt)) {

            throw unauthorized();
        }

        // Identidade obtida exclusivamente do registro persistido.
        BookingActor actor = BookingActor.customer(
                booking.customerId()
        );

        history.executeWithActor(
                tenantId,
                bookingId,
                booking.status(),
                BookingStatus.CANCELLED,
                actor,
                normalizedReason,
                cancelledAt
        );

        return cancelled(bookingId);
    }

    private ResponseStatusException unauthorized() {

        return new ResponseStatusException(
                HttpStatus.UNAUTHORIZED,
                "Credencial de agendamento inválida ou expirada."
        );
    }

    private Result cancelled(UUID bookingId) {

        return new Result(
                bookingId,
                BookingStatus.CANCELLED,
                PublicBookingActions.unavailable()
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
            BookingStatus status,
            PublicBookingActions actions
    ) {
    }
}
