package com.spaflow.customer.application.dto;

import java.time.Instant;
import java.util.UUID;

public record CustomerLinkRequestDetailsView(
        UUID requestId,
        UUID tenantId,
        CustomerLinkRequestState status,
        Instant createdAt,
        Instant expiresAt,
        Instant reviewedAt,
        Instant confirmedAt,
        Instant authorizationExpiresAt,
        boolean linked,
        boolean canConfirm
) {

    public static CustomerLinkRequestDetailsView from(
            CustomerLinkRequestDetails details,
            Instant now
    ) {

        var state = details.state(now);

        return new CustomerLinkRequestDetailsView(
                details.requestId(),
                details.tenantId(),
                state,
                details.createdAt(),
                details.expiresAt(),
                details.reviewedAt(),
                details.confirmedAt(),
                details.authorizationExpiresAt(),
                details.linked(),
                state == CustomerLinkRequestState.APPROVED
                        && !details.linked()
        );
    }
}
