package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.domain.exception.BookingNotFoundException;
import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.domain.model.BookingStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
public class FindBookingsUseCase {

    private final BookingRepositoryPort repository;

    public FindBookingsUseCase(BookingRepositoryPort repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public Booking findById(
            UUID tenantId,
            UUID bookingId
    ) {
        Objects.requireNonNull(tenantId, "Tenant obrigatório.");
        Objects.requireNonNull(bookingId, "Agendamento obrigatório.");

        return repository.findById(tenantId, bookingId)
                .orElseThrow(BookingNotFoundException::new);
    }

    @Transactional(readOnly = true)
    public List<Booking> execute(
            UUID tenantId,
            UUID customerId,
            UUID professionalId,
            BookingStatus status,
            Instant from,
            Instant to
    ) {
        Objects.requireNonNull(tenantId, "Tenant obrigatório.");

        if (from != null && to != null && !from.isBefore(to)) {
            throw new IllegalArgumentException(
                    "A data inicial deve ser anterior à data final."
            );
        }

        return repository.findAll(
                tenantId,
                customerId,
                professionalId,
                status,
                from,
                to
        );
    }
}
