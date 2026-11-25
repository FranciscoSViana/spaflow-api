package com.spaflow.booking.adapter.in.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

public record CreatePublicBookingRequest(

        @NotBlank
        @Pattern(regexp = "^[A-Za-z0-9_-]{43}$")
        String verificationToken,

        @NotNull
        UUID serviceId,

        @NotNull
        UUID professionalId,

        @NotNull
        Instant start,

        @Size(max = 1000)
        String customerMessage

) {

    @Override
    public String toString() {

        return "CreatePublicBookingRequest[" +
                "verificationToken=[REDACTED]" +
                ", serviceId=" + serviceId +
                ", professionalId=" + professionalId +
                ", start=" + start +
                ", customerMessage=[REDACTED]" +
                "]";
    }
}
