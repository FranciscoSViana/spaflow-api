package com.spaflow.report.domain.model;

import java.time.Instant;
import java.util.UUID;

public record BookingReportItem(
        UUID bookingId,
        UUID customerId,
        UUID serviceId,
        String serviceName,
        UUID professionalId,
        String professionalName,
        BookingReportStatus status,
        Instant startAt,
        Instant endAt,
        int durationMinutes,
        Instant createdAt
) {
}
