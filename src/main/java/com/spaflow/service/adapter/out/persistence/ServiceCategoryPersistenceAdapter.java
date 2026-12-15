package com.spaflow.service.adapter.out.persistence;

import com.spaflow.service.application.port.out.ServiceCategoryRepositoryPort;
import com.spaflow.service.domain.model.ServiceCategory;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class ServiceCategoryPersistenceAdapter implements ServiceCategoryRepositoryPort {

    private final SpringDataServiceCategoryRepository repository;

    public ServiceCategoryPersistenceAdapter(
            SpringDataServiceCategoryRepository repository
    ) {
        this.repository = repository;
    }

    @Override
    public ServiceCategory save(ServiceCategory category) {

        return repository.saveAndFlush(
                new ServiceCategoryJpaEntity(category)
        ).toDomain();
    }

    @Override
    public Optional<ServiceCategory> findByIdAndTenantId(
            UUID id,
            UUID tenantId
    ) {

        return repository.findByIdAndTenantId(id, tenantId)
                .map(ServiceCategoryJpaEntity::toDomain);
    }

    @Override
    public boolean existsByTenantIdAndNameIgnoreCase(
            UUID tenantId,
            String name
    ) {

        return repository.existsByTenantIdAndNameIgnoreCase(
                tenantId,
                name
        );
    }

    @Override
    public boolean existsByTenantIdAndNameIgnoreCaseAndIdNot(
            UUID tenantId,
            String name,
            UUID id
    ) {

        return repository
                .existsByTenantIdAndNameIgnoreCaseAndIdNot(
                        tenantId,
                        name,
                        id
                );
    }

    @Override
    public List<ServiceCategory> findAllByTenantId(
            UUID tenantId
    ) {

        return repository.findAllByTenantIdOrderByNameAsc(
                        tenantId
                )
                .stream()
                .map(ServiceCategoryJpaEntity::toDomain)
                .toList();
    }
}
