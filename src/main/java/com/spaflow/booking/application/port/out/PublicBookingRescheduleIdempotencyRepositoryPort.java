package com.spaflow.booking.application.port.out;

import com.spaflow.booking.domain.model.PublicBookingRescheduleIdempotency;

import java.util.Optional;
import java.util.UUID;

public interface PublicBookingRescheduleIdempotencyRepositoryPort {

    Optional<PublicBookingRescheduleIdempotency> find(
            UUID tenantId,
            UUID bookingId,
            UUID idempotencyKey
    );

    void save(PublicBookingRescheduleIdempotency idempotency);
}
