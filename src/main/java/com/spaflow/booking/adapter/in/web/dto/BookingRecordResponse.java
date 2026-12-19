package com.spaflow.booking.adapter.in.web.dto;

import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.domain.model.BookingStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Web projection; numbers are decimal strings to preserve BIGINT precision. */
public record BookingRecordResponse(
        UUID id,
        UUID tenantId,
        UUID customerId,
        UUID professionalId,
        UUID serviceId,

        Instant start,
        Instant end,

        Instant occupiedStart,
        Instant occupiedEnd,

        BookingStatus status,

        String serviceNameSnapshot,
        int durationMinutesSnapshot,
        int bufferBeforeMinutesSnapshot,
        int bufferAfterMinutesSnapshot,
        BigDecimal priceSnapshot,

        String customerMessage,

        Instant expiresAt,
        Instant createdAt,
        Instant updatedAt,

        long scheduleRevision,
        String recordNumber,
        String customerRecordNumber,
        String professionalRecordNumber
) {
    public static BookingRecordResponse from(Booking booking, String recordNumber,
                                             String customerRecordNumber, String professionalRecordNumber) {
        return new BookingRecordResponse(
                booking.id(),
                booking.tenantId(),
                booking.customerId(),
                booking.professionalId(),
                booking.serviceId(),
                booking.start(),
                booking.end(),
                booking.occupiedStart(),
                booking.occupiedEnd(),
                booking.status(),
                booking.serviceNameSnapshot(),
                booking.durationMinutesSnapshot(),
                booking.bufferBeforeMinutesSnapshot(),
                booking.bufferAfterMinutesSnapshot(),
                booking.priceSnapshot(),
                booking.customerMessage(),
                booking.expiresAt(),
                booking.createdAt(),
                booking.updatedAt(),
                booking.scheduleRevision(),
                recordNumber, customerRecordNumber, professionalRecordNumber);
    }
}
