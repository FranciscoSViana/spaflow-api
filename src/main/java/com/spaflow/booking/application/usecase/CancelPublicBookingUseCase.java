package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.port.out.BookingPolicyRepositoryPort;
import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.domain.exception.BookingConflictException;
import com.spaflow.booking.domain.exception.BookingNotFoundException;
import com.spaflow.booking.domain.model.*;
import com.spaflow.booking.domain.service.BookingCancellationValidator;
import com.spaflow.tenant.application.usecase.FindPublicTenantUseCase;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

@Service
public class CancelPublicBookingUseCase {

    private final FindPublicTenantUseCase tenantFinder;

    private final AuthorizePublicBookingAccessUseCase authorization;

    private final BookingRepositoryPort bookings;

    private final BookingPolicyRepositoryPort policies;

    private final RecordBookingStatusHistoryUseCase history;

    private final PublicBookingAccessRateLimitService rateLimit;

    private final Clock clock;

    public CancelPublicBookingUseCase(
            FindPublicTenantUseCase tenantFinder,
            AuthorizePublicBookingAccessUseCase authorization,
            BookingRepositoryPort bookings,
            BookingPolicyRepositoryPort policies,
            RecordBookingStatusHistoryUseCase history,
            PublicBookingAccessRateLimitService rateLimit,
            Clock clock
    ) {

        this.tenantFinder = tenantFinder;
        this.authorization = authorization;
        this.bookings = bookings;
        this.policies = policies;
        this.history = history;
        this.rateLimit = rateLimit;
        this.clock = clock;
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

        // Autorizar e bloquear a credencial.
        var credential = authorization.executeForUpdate(
                tenantId,
                bookingId,
                rawToken
        );

        // Consumir a cota do agendamento autorizado.
        rateLimit.enforceCancel(
                tenantId,
                bookingId
        );

        // Bloquear o agendamento.
        Booking booking = bookings.findByIdForUpdate(
                tenantId,
                bookingId
        ).orElseThrow(
                BookingNotFoundException::new
        );

        BookingPolicy policy = policies
                .findByTenantId(tenantId)
                .orElseGet(BookingPolicy::defaults);

        Instant now = clock.instant();

        // Revalidar após a espera pelos bloqueios.
        if (!credential.isActiveAt(now)) {

            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "Credencial de agendamento inválida ou expirada."
            );
        }

        // Repetição idempotente.
        if (booking.status() == BookingStatus.CANCELLED) {

            return cancelled(bookingId);
        }

        // Cliente nunca pode aplicar override.
        BookingCancellationValidator.validate(
                booking,
                policy,
                now,
                false
        );

        boolean updated = bookings.cancelIfAllowed(
                tenantId,
                bookingId,
                booking.status()
        );

        if (!updated) {

            throw new BookingConflictException(
                    "O agendamento não pode mais ser cancelado."
            );
        }

        // Identidade derivada do banco, nunca do request.
        BookingActor actor = BookingActor.customer(
                booking.customerId()
        );

        history.executeWithActor(
                tenantId,
                bookingId,
                booking.status(),
                BookingStatus.CANCELLED,
                actor,
                normalizedReason
        );

        return cancelled(bookingId);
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
