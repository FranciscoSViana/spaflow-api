package com.spaflow.booking.adapter.in.web.dto;

import com.spaflow.booking.application.usecase.GetPublicBookingUseCase;
import com.spaflow.booking.domain.model.BookingStatus;
import com.spaflow.booking.domain.model.PublicBookingActions;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record PublicBookingManagementResponse(

        UUID bookingId,

        UUID serviceId,

        UUID professionalId,

        String serviceName,

        String professionalName,

        Instant start,

        Instant end,

        String timezone,

        BookingStatus status,

        long scheduleRevision,

        BigDecimal price,

        String currency,

        Instant expiresAt,

        PublicBookingActions actions

) {

    public static PublicBookingManagementResponse from(
            GetPublicBookingUseCase.Result result
    ) {

        return new PublicBookingManagementResponse(
                result.bookingId(),
                result.serviceId(),
                result.professionalId(),
                result.serviceName(),
                result.professionalName(),
                result.start(),
                result.end(),
                result.timezone(),
                result.status(),
                result.scheduleRevision(),
                result.price(),
                "BRL",
                result.expiresAt(),
                result.actions()
        );
    }
}
