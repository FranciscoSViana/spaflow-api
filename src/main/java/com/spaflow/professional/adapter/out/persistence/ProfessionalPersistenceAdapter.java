package com.spaflow.professional.adapter.out.persistence;

import com.spaflow.professional.application.port.out.ProfessionalRepositoryPort;
import com.spaflow.professional.domain.model.Professional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public class ProfessionalPersistenceAdapter
        implements ProfessionalRepositoryPort {

    private final SpringDataProfessionalRepository repository;

    public ProfessionalPersistenceAdapter(
            SpringDataProfessionalRepository repository
    ) {
        this.repository = repository;
    }

    @Override
    public Professional save(Professional professional) {
        ProfessionalJpaEntity entity = repository
                .findByIdAndTenantId(
                        professional.id(), professional.tenantId()
                )
                .orElseGet(() -> new ProfessionalJpaEntity(professional));

        entity.update(professional);

        return repository.saveAndFlush(entity).toDomain();
    }

    @Override
    public Optional<Professional> findByIdAndTenantId(
            UUID id, UUID tenantId
    ) {
        return repository.findByIdAndTenantId(id, tenantId)
                .map(ProfessionalJpaEntity::toDomain);
    }

    @Override
    public Page<Professional> findAllByTenantId(
            UUID tenantId, Pageable pageable
    ) {
        return repository.findAllByTenantId(tenantId, pageable)
                .map(ProfessionalJpaEntity::toDomain);
    }
}
