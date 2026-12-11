package com.spaflow.identity.application.port.out;

import java.time.Instant;
import java.util.UUID;

public interface GlobalSessionRevocationPort {

    int revokeAll(
            UUID userId,
            Instant revokedAt
    );
}
