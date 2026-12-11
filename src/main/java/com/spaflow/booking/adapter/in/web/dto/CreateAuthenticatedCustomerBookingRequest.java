package com.spaflow.booking.adapter.in.web.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

public record CreateAuthenticatedCustomerBookingRequest(

        @NotNull
        UUID serviceId,

        @NotNull
        UUID professionalId,

        @NotNull
        Instant start,

        @Size(max = 30)
        String phone,

        @Size(max = 1000)
        String customerMessage

) {

    @Override
    public String toString() {

        return "CreateAuthenticatedCustomerBookingRequest["
                + "serviceId=" + serviceId
                + ", professionalId=" + professionalId
                + ", start=" + start
                + ", phone=[REDACTED]"
                + ", customerMessage=[REDACTED]"
                + "]";
    }
}
