package com.spaflow.identity.adapter.out.persistence;

import com.spaflow.identity.application.port.out.RefreshSessionRepositoryPort;
import com.spaflow.identity.domain.model.RefreshSession;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Repository
public class RefreshSessionPersistenceAdapter implements RefreshSessionRepositoryPort {

    private final SpringDataRefreshSessionRepository repository;

    public RefreshSessionPersistenceAdapter(
            SpringDataRefreshSessionRepository repository
    ) {
        this.repository = repository;
    }

    @Override
    public RefreshSession save(RefreshSession session) {
        return repository.save(
                RefreshSessionJpaEntity.fromDomain(session)
        ).toDomain();
    }

    @Override
    public Optional<RefreshSession> findById(UUID id) {
        return repository.findById(id)
                .map(RefreshSessionJpaEntity::toDomain);
    }

    @Override
    public Optional<RefreshSession> findByTokenHash(
            String tokenHash
    ) {
        return repository.findByTokenHash(tokenHash)
                .map(RefreshSessionJpaEntity::toDomain);
    }


    @Override
    public Optional<RefreshSession> findByTokenHashForUpdate(
            String tokenHash
    ) {
        return repository.findByTokenHashForUpdate(tokenHash)
                .map(RefreshSessionJpaEntity::toDomain);
    }

    @Override
    public int revokeActiveSessionsByFamilyId(UUID familyId, Instant revokedAt) {
        return repository.revokeActiveSessionsByFamilyId(
                familyId,
                revokedAt
        );
    }

    @Override
    public Optional<UUID> findFamilyIdByTokenHash(String tokenHash) {
        return repository.findFamilyIdByTokenHash(tokenHash);
    }
}
