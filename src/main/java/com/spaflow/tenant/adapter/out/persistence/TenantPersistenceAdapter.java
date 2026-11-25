package com.spaflow.tenant.adapter.out.persistence;

import com.spaflow.tenant.application.model.TenantPage;
import com.spaflow.tenant.application.port.out.TenantRepositoryPort;
import com.spaflow.tenant.domain.model.Tenant;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public class TenantPersistenceAdapter implements TenantRepositoryPort {

    private final SpringDataTenantRepository repository;

    public TenantPersistenceAdapter(
            SpringDataTenantRepository repository
    ) {
        this.repository = repository;
    }

    @Override
    public Tenant save(Tenant tenant) {
        TenantJpaEntity entity = toEntity(tenant);

        TenantJpaEntity saved = repository.saveAndFlush(entity);

        return toDomain(saved);
    }

    @Override
    public Optional<Tenant> findById(UUID id) {
        return repository.findById(id)
                .map(this::toDomain);
    }

    @Override
    public boolean existsBySlug(String slug) {
        return repository.existsBySlug(slug);
    }

    @Override
    public TenantPage<Tenant> findAll(int page, int size) {

        var pageable = PageRequest.of(
                page,
                size,
                Sort.by(
                        Sort.Order.desc("createdAt"),
                        Sort.Order.desc("id")
                )
        );

        var result = repository.findAll(pageable);

        return new TenantPage<>(
                result.getContent()
                        .stream()
                        .map(this::toDomain)
                        .toList(),
                result.getNumber(),
                result.getSize(),
                result.getTotalElements(),
                result.getTotalPages()
        );
    }

    private TenantJpaEntity toEntity(Tenant tenant) {
        return new TenantJpaEntity(
                tenant.getId(),
                tenant.getName(),
                tenant.getSlug(),
                tenant.getStatus(),
                tenant.getTimezone(),
                tenant.getCreatedAt(),
                tenant.getUpdatedAt()
        );
    }

    private Tenant toDomain(TenantJpaEntity entity) {
        return Tenant.restore(
                entity.getId(),
                entity.getName(),
                entity.getSlug(),
                entity.getStatus(),
                entity.getTimezone(),
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }
}
