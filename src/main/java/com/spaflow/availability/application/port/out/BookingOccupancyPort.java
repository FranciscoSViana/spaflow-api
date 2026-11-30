package com.spaflow.availability.application.port.out;

import com.spaflow.availability.domain.model.OccupiedInterval;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface BookingOccupancyPort {

    List<OccupiedInterval> findOccupiedIntervals(
            UUID tenantId,
            UUID professionalId,
            Instant from,
            Instant to
    );

    List<OccupiedInterval> findOccupiedIntervalsExcluding(
            UUID tenantId,
            UUID professionalId,
            Instant from,
            Instant to,
            UUID excludedBookingId
    );

    List<OccupiedInterval> findPhysicalOccupiedIntervals(
            UUID tenantId,
            UUID professionalId,
            Instant from,
            Instant to,
            UUID excludedBookingId
    );
}
