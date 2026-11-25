package com.spaflow.customer.application.usecase;

import com.spaflow.customer.domain.model.VerificationChannel;
import com.spaflow.shared.application.usecase.RateLimitService;
import org.springframework.stereotype.Service;

import java.util.Objects;
import java.util.UUID;

@Service
public class PublicOtpRateLimitService {

    private final RateLimitService rateLimitService;

    public PublicOtpRateLimitService(
            RateLimitService rateLimitService
    ) {
        this.rateLimitService = rateLimitService;
    }

    public void enforceSend(
            UUID tenantId,
            VerificationChannel channel,
            String destination
    ) {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(channel);
        Objects.requireNonNull(destination);

        String globalSubject =
                channel.name() + ":" + destination;

        String tenantSubject =
                tenantId + ":" + globalSubject;

        rateLimitService.enforce(
                "OTP_SEND_TENANT_DESTINATION",
                tenantSubject
        );

        rateLimitService.enforce(
                "OTP_SEND_GLOBAL_DESTINATION",
                globalSubject
        );
    }

    public void enforceVerify(
            UUID tenantId,
            UUID verificationId
    ) {

        rateLimitService.enforce(
                "OTP_VERIFY_CHALLENGE",
                challengeSubject(
                        tenantId,
                        verificationId
                )
        );
    }

    public void enforceResend(
            UUID tenantId,
            UUID verificationId
    ) {

        rateLimitService.enforce(
                "OTP_RESEND_CHALLENGE",
                challengeSubject(
                        tenantId,
                        verificationId
                )
        );
    }

    private String challengeSubject(
            UUID tenantId,
            UUID verificationId
    ) {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(verificationId);

        return tenantId + ":" + verificationId;
    }
}
