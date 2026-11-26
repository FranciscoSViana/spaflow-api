package com.spaflow.booking.application.usecase;

import com.spaflow.customer.domain.model.VerificationChannel;
import com.spaflow.shared.application.usecase.RateLimitService;
import org.springframework.stereotype.Service;

import java.util.UUID;

@Service
public class PublicBookingAccessRateLimitService {

    private final RateLimitService rateLimit;

    public PublicBookingAccessRateLimitService(
            RateLimitService rateLimit
    ) {
        this.rateLimit = rateLimit;
    }

    public void enforceStart(
            UUID tenantId,
            UUID bookingId
    ) {
        rateLimit.enforce(
                "BOOKING_ACCESS_START_BOOKING",
                tenantId + ":" + bookingId
        );
    }

    public void enforceRead(
            UUID tenantId,
            UUID bookingId
    ) {
        rateLimit.enforce(
                "BOOKING_ACCESS_READ_BOOKING",
                tenantId + ":" + bookingId
        );
    }

    public void enforceVerify(
            UUID tenantId,
            UUID bookingId,
            UUID verificationId
    ) {
        rateLimit.enforce(
                "BOOKING_ACCESS_VERIFY_CHALLENGE",
                challengeSubject(
                        tenantId,
                        bookingId,
                        verificationId
                )
        );
    }

    public void enforceResend(
            UUID tenantId,
            UUID bookingId,
            UUID verificationId
    ) {
        rateLimit.enforce(
                "BOOKING_ACCESS_RESEND_CHALLENGE",
                challengeSubject(
                        tenantId,
                        bookingId,
                        verificationId
                )
        );
    }

    public void enforceSend(
            UUID tenantId,
            VerificationChannel channel,
            String destination
    ) {

        String globalSubject =
                channel.name() + ":" + destination;

        String tenantSubject =
                tenantId + ":" + globalSubject;

        rateLimit.enforce(
                "BOOKING_ACCESS_SEND_TENANT_DESTINATION",
                tenantSubject
        );

        rateLimit.enforce(
                "OTP_SEND_TENANT_DESTINATION",
                tenantSubject
        );

        rateLimit.enforce(
                "OTP_SEND_GLOBAL_DESTINATION",
                globalSubject
        );
    }

    public void enforceCancel(
            UUID tenantId,
            UUID bookingId
    ) {

        rateLimit.enforce(
                "BOOKING_ACCESS_CANCEL_BOOKING",
                tenantId + ":" + bookingId
        );
    }

    public void enforceReschedule(
            UUID tenantId,
            UUID bookingId
    ) {

        rateLimit.enforce(
                "BOOKING_ACCESS_RESCHEDULE_BOOKING",
                tenantId + ":" + bookingId
        );
    }

    private String challengeSubject(
            UUID tenantId,
            UUID bookingId,
            UUID verificationId
    ) {
        return tenantId + ":" +
                bookingId + ":" +
                verificationId;
    }
}
