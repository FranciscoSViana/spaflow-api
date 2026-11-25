package com.spaflow.customer.adapter.in.web.dto;

import com.spaflow.customer.application.usecase.PublicCustomerVerificationService;
import com.spaflow.customer.domain.model.VerificationChannel;

import java.time.Instant;
import java.util.UUID;

public record StartPublicVerificationResponse(

        UUID verificationId,
        VerificationChannel channel,
        Instant expiresAt

) {

    public static StartPublicVerificationResponse from(
            PublicCustomerVerificationService.StartResult result
    ) {

        return new StartPublicVerificationResponse(
                result.verificationId(),
                result.channel(),
                result.expiresAt()
        );
    }
}
