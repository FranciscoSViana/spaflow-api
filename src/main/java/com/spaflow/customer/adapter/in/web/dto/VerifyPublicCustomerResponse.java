package com.spaflow.customer.adapter.in.web.dto;

import com.spaflow.customer.application.usecase.PublicCustomerVerificationService;

import java.time.Instant;

public record VerifyPublicCustomerResponse(

        boolean verified,
        String verificationToken,
        Instant tokenExpiresAt

) {

    public static VerifyPublicCustomerResponse from(
            PublicCustomerVerificationService.VerifyResult result
    ) {

        return new VerifyPublicCustomerResponse(
                result.verified(),
                result.verificationToken(),
                result.tokenExpiresAt()
        );
    }

    @Override
    public String toString() {

        return "VerifyPublicCustomerResponse[" +
                "verified=" + verified +
                ", verificationToken=REDACTED" +
                ", tokenExpiresAt=" + tokenExpiresAt +
                "]";
    }
}
