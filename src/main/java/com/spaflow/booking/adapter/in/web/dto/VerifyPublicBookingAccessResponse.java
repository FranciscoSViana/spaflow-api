package com.spaflow.booking.adapter.in.web.dto;

import java.time.Instant;

public record VerifyPublicBookingAccessResponse(

        boolean verified,

        String accessToken,

        Instant expiresAt

) {

    @Override
    public String toString() {

        return "VerifyPublicBookingAccessResponse[" +
                "verified=" + verified +
                ", accessToken=REDACTED" +
                ", expiresAt=" + expiresAt +
                "]";
    }
}
