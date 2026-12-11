package com.spaflow.customer.application.dto;

import com.spaflow.customer.domain.model.CustomerLinkRequest;
import com.spaflow.customer.domain.model.CustomerLinkRequestStatus;

import java.time.Instant;
import java.util.UUID;

public record CustomerLinkRequestView(
        UUID requestId,
        UUID tenantId,
        CustomerLinkRequestStatus status,
        Instant createdAt,
        Instant expiresAt,
        Instant reviewedAt
) {

    public static CustomerLinkRequestView from(
            CustomerLinkRequest request,
            Instant now
    ) {

        var status = request.status();

        if (status == CustomerLinkRequestStatus.PENDING
                && !now.isBefore(request.expiresAt())) {

            status = CustomerLinkRequestStatus.EXPIRED;
        }

        return new CustomerLinkRequestView(
                request.id(),
                request.tenantId(),
                status,
                request.createdAt(),
                request.expiresAt(),
                request.reviewedAt()
        );
    }
}
