package com.spaflow.service.adapter.out.persistence;

import com.spaflow.service.application.port.out.SpaServiceRepositoryPort;
import com.spaflow.service.domain.model.ServiceStatus;
import com.spaflow.service.domain.model.SpaService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public class SpaServicePersistenceAdapter
        implements SpaServiceRepositoryPort {

    private final SpringDataSpaServiceRepository repository;

    public SpaServicePersistenceAdapter(
            SpringDataSpaServiceRepository repository
    ) {
        this.repository = repository;
    }

    @Override
    public SpaService save(SpaService service) {
        SpaServiceJpaEntity entity = repository
                .findByIdAndTenantId(
                        service.id(), service.tenantId()
                )
                .orElseGet(() -> new SpaServiceJpaEntity(service));

        entity.update(service);

        return repository.saveAndFlush(entity).toDomain();
    }

    @Override
    public Optional<SpaService> findByIdAndTenantId(
            UUID id,
            UUID tenantId
    ) {
        return repository.findByIdAndTenantId(id, tenantId)
                .map(SpaServiceJpaEntity::toDomain);
    }

    @Override
    public boolean existsByTenantIdAndNameIgnoreCase(
            UUID tenantId,
            String name
    ) {
        return repository.existsByTenantIdAndNameIgnoreCase(
                tenantId, name
        );
    }

    @Override
    public boolean existsByTenantIdAndNameIgnoreCaseAndIdNot(
            UUID tenantId,
            String name,
            UUID id
    ) {
        return repository.existsByTenantIdAndNameIgnoreCaseAndIdNot(
                tenantId, name, id
        );
    }

    @Override
    public Page<SpaService> search(
            UUID tenantId,
            String search,
            UUID categoryId,
            ServiceStatus status,
            Pageable pageable
    ) {
        return repository.search(
                tenantId, search, categoryId, status, pageable
        ).map(SpaServiceJpaEntity::toDomain);
    }
}
