package com.spaflow.booking.adapter.in.web.dto;

import com.spaflow.booking.application.usecase.ReschedulePublicBookingUseCase;
import com.spaflow.booking.domain.model.BookingStatus;
import com.spaflow.booking.domain.model.PublicBookingActions;

import java.time.Instant;
import java.util.UUID;

public record ReschedulePublicBookingResponse(

        UUID bookingId,

        Instant start,

        Instant end,

        BookingStatus status,

        long scheduleRevision,

        PublicBookingActions actions,

        boolean replayed

) {

    public static ReschedulePublicBookingResponse from(
            ReschedulePublicBookingUseCase.Result result
    ) {

        return new ReschedulePublicBookingResponse(
                result.bookingId(),
                result.start(),
                result.end(),
                result.status(),
                result.scheduleRevision(),
                result.actions(),
                result.replayed()
        );
    }
}
