package com.spaflow.customer.application.dto;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record IssuedCustomerLinkAuthorization(
        UUID authorizationId,
        String authorizationToken,
        Instant expiresAt
) {

    public IssuedCustomerLinkAuthorization {

        Objects.requireNonNull(authorizationId);
        Objects.requireNonNull(authorizationToken);
        Objects.requireNonNull(expiresAt);
    }

    @Override
    public String toString() {

        return "IssuedCustomerLinkAuthorization["
                + "authorizationId=" + authorizationId
                + ", authorizationToken=REDACTED"
                + ", expiresAt=" + expiresAt
                + "]";
    }
}
