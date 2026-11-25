package com.spaflow.tenant.adapter.out.persistence;

import com.spaflow.tenant.application.port.out.TenantDomainRepositoryPort;
import com.spaflow.tenant.domain.model.TenantDomain;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public class TenantDomainPersistenceAdapter
        implements TenantDomainRepositoryPort {

    private final SpringDataTenantDomainRepository repository;

    public TenantDomainPersistenceAdapter(
            SpringDataTenantDomainRepository repository
    ) {
        this.repository = repository;
    }

    @Override
    public boolean existsByHostname(String hostname) {
        return repository.existsByHostname(hostname);
    }

    @Override
    public TenantDomain save(TenantDomain domain) {
        return repository.saveAndFlush(
                new TenantDomainJpaEntity(domain)
        ).toDomain();
    }

    @Override
    public List<TenantDomain> findByTenantId(UUID tenantId) {
        return repository
                .findByTenantIdOrderByCreatedAtAsc(tenantId)
                .stream()
                .map(TenantDomainJpaEntity::toDomain)
                .toList();
    }
}
