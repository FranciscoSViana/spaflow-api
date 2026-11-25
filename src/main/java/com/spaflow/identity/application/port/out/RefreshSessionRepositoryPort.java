package com.spaflow.identity.application.port.out;

import com.spaflow.identity.domain.model.RefreshSession;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface RefreshSessionRepositoryPort {

    RefreshSession save(RefreshSession session);

    Optional<RefreshSession> findById(UUID id);

    Optional<RefreshSession> findByTokenHash(String tokenHash);

    Optional<RefreshSession> findByTokenHashForUpdate(String tokenHash);

    int revokeActiveSessionsByFamilyId(UUID familyId, Instant revokedAt);

    Optional<UUID> findFamilyIdByTokenHash(String tokenHash);
}
