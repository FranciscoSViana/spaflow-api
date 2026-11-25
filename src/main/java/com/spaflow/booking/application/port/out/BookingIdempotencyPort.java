package com.spaflow.booking.application.port.out;

import java.util.Optional;
import java.util.UUID;

public interface BookingIdempotencyPort {

    boolean claim(UUID tenantId, String key, String requestHash);

    Optional<Entry> find(UUID tenantId, String key);

    void complete(UUID tenantId, String key, UUID bookingId);

    record Entry(String requestHash, UUID bookingId) {
    }
}
