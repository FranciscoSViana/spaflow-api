package com.spaflow.booking.adapter.in.web.dto;

import java.time.Instant;
import java.util.UUID;

public record StartPublicBookingAccessVerificationResponse(

        UUID verificationId,

        Instant expiresAt

) {
}
