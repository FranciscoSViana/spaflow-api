package com.spaflow.booking.domain.model;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record PublicBookingAccessToken(

        UUID id,

        UUID tenantId,

        UUID bookingId,

        String tokenHash,

        Instant createdAt,

        Instant expiresAt,

        Instant revokedAt

) {

    public PublicBookingAccessToken {

        Objects.requireNonNull(id);
        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(bookingId);
        Objects.requireNonNull(tokenHash);
        Objects.requireNonNull(createdAt);
        Objects.requireNonNull(expiresAt);

        if (!tokenHash.matches("^[a-f0-9]{64}$")) {

            throw new IllegalArgumentException(
                    "Hash da credencial inválido."
            );
        }

        if (!expiresAt.isAfter(createdAt)) {

            throw new IllegalArgumentException(
                    "Expiração da credencial inválida."
            );
        }

        if (revokedAt != null
                && revokedAt.isBefore(createdAt)) {

            throw new IllegalArgumentException(
                    "Revogação da credencial inválida."
            );
        }
    }

    public boolean isActiveAt(Instant now) {

        Objects.requireNonNull(now);

        return revokedAt == null
                && !now.isBefore(createdAt)
                && expiresAt.isAfter(now);
    }

    @Override
    public String toString() {

        return "PublicBookingAccessToken[" +
                "id=" + id +
                ", tenantId=" + tenantId +
                ", bookingId=" + bookingId +
                ", tokenHash=[REDACTED]" +
                ", createdAt=" + createdAt +
                ", expiresAt=" + expiresAt +
                ", revokedAt=" + revokedAt +
                "]";
    }
}
