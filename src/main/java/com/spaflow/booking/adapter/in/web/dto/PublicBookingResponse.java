package com.spaflow.booking.adapter.in.web.dto;

import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.domain.model.BookingStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record PublicBookingResponse(

        UUID bookingId,
        UUID serviceId,
        UUID professionalId,
        String serviceName,
        Instant start,
        Instant end,
        BookingStatus status,
        BigDecimal price,
        Instant expiresAt

) {

    public static PublicBookingResponse from(
            Booking booking
    ) {

        return new PublicBookingResponse(
                booking.id(),
                booking.serviceId(),
                booking.professionalId(),
                booking.serviceNameSnapshot(),
                booking.start(),
                booking.end(),
                booking.status(),
                booking.priceSnapshot(),
                booking.expiresAt()
        );
    }
}
