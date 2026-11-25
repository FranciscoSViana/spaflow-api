package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.model.BookingPolicyOverride;
import com.spaflow.booking.application.port.out.BookingPolicyRepositoryPort;
import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.domain.exception.BookingConflictException;
import com.spaflow.booking.domain.exception.BookingNotFoundException;
import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.domain.model.BookingPolicy;
import com.spaflow.booking.domain.model.BookingStatus;
import com.spaflow.booking.domain.service.BookingPolicyValidator;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Service
public class CancelBookingUseCase {

    private final BookingRepositoryPort repository;
    private final Clock clock;
    private final RecordBookingStatusHistoryUseCase historyUseCase;
    private final BookingPolicyRepositoryPort bookingPolicyRepository;
    private final RecordBookingPolicyOverrideAuditUseCase overrideAuditUseCase;

    public CancelBookingUseCase(
            BookingRepositoryPort repository,
            Clock clock, RecordBookingStatusHistoryUseCase historyUseCase, BookingPolicyRepositoryPort bookingPolicyRepository, RecordBookingPolicyOverrideAuditUseCase overrideAuditUseCase
    ) {
        this.repository = repository;
        this.clock = clock;
        this.historyUseCase = historyUseCase;
        this.bookingPolicyRepository = bookingPolicyRepository;
        this.overrideAuditUseCase = overrideAuditUseCase;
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
        Objects.requireNonNull(tenantId, "Tenant obrigatório.");
        Objects.requireNonNull(bookingId, "Agendamento obrigatório.");
        Objects.requireNonNull(changedBy, "Responsável obrigatório.");
        Objects.requireNonNull(override, "Override obrigatório.");

        Booking booking = repository.findById(tenantId, bookingId)
                .orElseThrow(BookingNotFoundException::new);

        if (!booking.status().canCancel()) {
            throw new BookingConflictException(
                    "O agendamento não pode ser cancelado no status atual."
            );
        }

        Instant now = clock.instant();

        BookingPolicy policy = bookingPolicyRepository
                .findByTenantId(tenantId)
                .orElseGet(BookingPolicy::defaults);

        BookingPolicyValidator.validateCancellation(
                policy,
                booking.start(),
                now,
                override.authorized()
        );

        boolean updated = repository.cancelIfAllowed(
                tenantId,
                bookingId,
                booking.status()
        );

        if (!updated) {
            throw new BookingConflictException(
                    "O agendamento foi alterado por outra operação. " +
                            "Consulte o status atual e tente novamente."
            );
        }

        historyUseCase.execute(
                tenantId,
                bookingId,
                booking.status(),
                BookingStatus.CANCELLED,
                changedBy,
                null
        );

        overrideAuditUseCase.execute(
                tenantId,
                bookingId,
                changedBy,
                "CANCEL",
                override
        );

        return repository.findById(tenantId, bookingId)
                .orElseThrow(BookingNotFoundException::new);
    }
}
