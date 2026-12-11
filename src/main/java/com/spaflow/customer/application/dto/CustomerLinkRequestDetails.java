package com.spaflow.customer.application.dto;

import com.spaflow.customer.domain.model.CustomerLinkRequestStatus;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record CustomerLinkRequestDetails(
        UUID requestId,
        UUID tenantId,
        CustomerLinkRequestStatus status,
        Instant createdAt,
        Instant expiresAt,
        Instant reviewedAt,
        Instant confirmedAt,
        Instant authorizationExpiresAt,
        Instant authorizationConsumedAt,
        Instant authorizationRevokedAt,
        boolean linked
) {

    public CustomerLinkRequestDetails {

        Objects.requireNonNull(requestId);
        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(status);
        Objects.requireNonNull(createdAt);
        Objects.requireNonNull(expiresAt);
    }

    public CustomerLinkRequestState state(Instant now) {

        Objects.requireNonNull(now);

        if (status == CustomerLinkRequestStatus.APPROVED) {

            if (confirmedAt != null && linked) {
                return CustomerLinkRequestState.CONFIRMED;
            }

            if (authorizationRevokedAt != null) {
                return CustomerLinkRequestState.AUTHORIZATION_REVOKED;
            }

            if (authorizationExpiresAt == null
                    || authorizationConsumedAt != null
                    || confirmedAt != null) {

                return CustomerLinkRequestState.AUTHORIZATION_UNAVAILABLE;
            }

            if (!now.isBefore(authorizationExpiresAt)) {
                return CustomerLinkRequestState.AUTHORIZATION_EXPIRED;
            }

            return CustomerLinkRequestState.APPROVED;
        }

        if (status == CustomerLinkRequestStatus.PENDING
                && !now.isBefore(expiresAt)) {

            return CustomerLinkRequestState.EXPIRED;
        }

        return CustomerLinkRequestState.valueOf(
                status.name()
        );
    }
}
