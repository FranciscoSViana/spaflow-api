package com.spaflow.booking.application.port.out;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface BookingExpirationRepositoryPort {

    List<ExpiredBookingCandidate> findDueForUpdate(
            Instant now,
            int limit
    );

    boolean expireIfDue(
            UUID tenantId,
            UUID bookingId,
            Instant now
    );

    List<ExpiredBookingCandidate> findDueForProfessionalForUpdate(
            UUID tenantId,
            UUID professionalId,
            Instant now,
            int limit
    );

    List<ExpiredBookingCandidate> findDueOverlappingForUpdate(
            UUID tenantId,
            UUID professionalId,
            Instant occupiedStart,
            Instant occupiedEnd
    );
}
