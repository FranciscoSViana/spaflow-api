package com.spaflow.identity.adapter.out.persistence;

import com.spaflow.identity.application.port.out.RefreshSessionFamilyRepositoryPort;
import com.spaflow.identity.domain.model.RefreshSessionFamily;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public class RefreshSessionFamilyPersistenceAdapter
        implements RefreshSessionFamilyRepositoryPort {

    private final SpringDataRefreshSessionFamilyRepository repository;

    public RefreshSessionFamilyPersistenceAdapter(
            SpringDataRefreshSessionFamilyRepository repository
    ) {
        this.repository = repository;
    }

    @Override
    public RefreshSessionFamily save(RefreshSessionFamily family) {
        return repository.save(
                RefreshSessionFamilyJpaEntity.fromDomain(family)
        ).toDomain();
    }

    @Override
    public Optional<RefreshSessionFamily> findByIdForUpdate(UUID id) {
        return repository.findByIdForUpdate(id)
                .map(RefreshSessionFamilyJpaEntity::toDomain);
    }
}
