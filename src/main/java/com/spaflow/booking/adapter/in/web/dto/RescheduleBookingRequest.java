package com.spaflow.booking.adapter.in.web.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public record RescheduleBookingRequest(

        @NotNull
        Instant start,

        @Size(max = 500)
        String reason,

        Boolean overrideRequested,

        @Size(max = 500)
        String overrideReason

) {

    public RescheduleBookingRequest {
        overrideRequested = Boolean.TRUE.equals(overrideRequested);
    }
}
