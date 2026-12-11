package com.spaflow.identity.application.port.out;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface UserAccessTokenRevocationPort {

    Optional<Instant> findRevokedBefore(UUID userId);
}
