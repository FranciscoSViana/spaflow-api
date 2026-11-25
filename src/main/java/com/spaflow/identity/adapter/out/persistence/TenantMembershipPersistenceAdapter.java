package com.spaflow.identity.adapter.out.persistence;

import com.spaflow.identity.application.port.out.TenantMembershipRepositoryPort;
import com.spaflow.identity.domain.model.TenantMembership;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class TenantMembershipPersistenceAdapter implements TenantMembershipRepositoryPort {

    private final SpringDataTenantMembershipRepository repository;

    public TenantMembershipPersistenceAdapter(
            SpringDataTenantMembershipRepository repository
    ) {
        this.repository = repository;
    }

    @Override
    public TenantMembership save(TenantMembership membership) {
        return repository.save(
                TenantMembershipJpaEntity.fromDomain(membership)
        ).toDomain();
    }

    @Override
    public Optional<TenantMembership> findByTenantIdAndUserId(
            UUID tenantId,
            UUID userId
    ) {
        return repository
                .findByTenantIdAndUserId(tenantId, userId)
                .map(TenantMembershipJpaEntity::toDomain);
    }

    @Override
    public List<TenantMembership> findByUserId(UUID userId) {
        return repository.findByUserId(userId)
                .stream()
                .map(TenantMembershipJpaEntity::toDomain)
                .toList();
    }

    @Override
    public List<TenantMembership> findByTenantId(UUID tenantId) {
        return repository.findByTenantId(tenantId)
                .stream()
                .map(TenantMembershipJpaEntity::toDomain)
                .toList();
    }
}
