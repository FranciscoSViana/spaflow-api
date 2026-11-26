package com.spaflow.booking.application.port.out;

import com.spaflow.booking.domain.model.PublicBookingAccessToken;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface PublicBookingAccessTokenRepositoryPort {

    void save(PublicBookingAccessToken token);

    Optional<PublicBookingAccessToken> find(
            UUID tenantId,
            UUID bookingId,
            String tokenHash
    );

    boolean revoke(
            UUID tenantId,
            UUID bookingId,
            UUID tokenId,
            Instant revokedAt
    );

    int revokeAll(
            UUID tenantId,
            UUID bookingId,
            Instant revokedAt
    );

    Optional<PublicBookingAccessToken> findForUpdate(
            UUID tenantId,
            UUID bookingId,
            String tokenHash
    );
}
