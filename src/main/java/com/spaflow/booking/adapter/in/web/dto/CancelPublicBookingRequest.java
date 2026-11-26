package com.spaflow.booking.adapter.in.web.dto;

import jakarta.validation.constraints.Size;

public record CancelPublicBookingRequest(

        @Size(max = 500)
        String reason

) {

    @Override
    public String toString() {

        return "CancelPublicBookingRequest[reason=REDACTED]";
    }
}
