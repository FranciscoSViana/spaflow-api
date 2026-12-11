package com.spaflow.customer.domain.model;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record CustomerLinkRequest(
        UUID id,
        UUID userId,
        UUID tenantId,
        CustomerLinkRequestStatus status,
        Instant createdAt,
        Instant expiresAt,
        Instant reviewedAt,
        UUID reviewedByUserId,
        UUID authorizationId
) {

    public CustomerLinkRequest {

        Objects.requireNonNull(id);
        Objects.requireNonNull(userId);
        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(status);
        Objects.requireNonNull(createdAt);
        Objects.requireNonNull(expiresAt);

        if (!expiresAt.isAfter(createdAt)) {
            throw new IllegalArgumentException(
                    "Expiração da solicitação inválida."
            );
        }

        boolean reviewed =
                status == CustomerLinkRequestStatus.APPROVED
                        || status == CustomerLinkRequestStatus.REJECTED;

        if (reviewed != (reviewedAt != null)
                || reviewed != (reviewedByUserId != null)) {

            throw new IllegalArgumentException(
                    "Estado de revisão inválido."
            );
        }

        if ((status == CustomerLinkRequestStatus.APPROVED)
                != (authorizationId != null)) {

            throw new IllegalArgumentException(
                    "Estado de autorização inválido."
            );
        }

        if (reviewedAt != null
                && (reviewedAt.isBefore(createdAt)
                || !reviewedAt.isBefore(expiresAt))) {

            throw new IllegalArgumentException(
                    "Data de revisão inválida."
            );
        }
    }

    public static CustomerLinkRequest create(
            UUID userId,
            UUID tenantId,
            Instant now,
            Instant expiresAt
    ) {

        return new CustomerLinkRequest(
                UUID.randomUUID(),
                userId,
                tenantId,
                CustomerLinkRequestStatus.PENDING,
                now,
                expiresAt,
                null,
                null,
                null
        );
    }

    public boolean canReview(Instant now) {

        Objects.requireNonNull(now);

        return status == CustomerLinkRequestStatus.PENDING
                && !now.isBefore(createdAt)
                && now.isBefore(expiresAt);
    }
}
