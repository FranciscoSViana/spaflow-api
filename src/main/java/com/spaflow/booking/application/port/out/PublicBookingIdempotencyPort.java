package com.spaflow.booking.application.port.out;

import java.util.Optional;
import java.util.UUID;

public interface PublicBookingIdempotencyPort {

    record Entry(
            UUID verificationId,
            String requestHash,
            UUID bookingId
    ) {
    }

    Optional<Entry> find(
            UUID tenantId,
            UUID idempotencyKey
    );

    void save(
            UUID tenantId,
            UUID idempotencyKey,
            UUID verificationId,
            String requestHash,
            UUID bookingId
    );
}
