package com.spaflow.professional.adapter.out.persistence;

import com.spaflow.professional.application.port.out.ProfessionalServiceRepositoryPort;
import com.spaflow.professional.domain.model.ProfessionalService;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public class ProfessionalServicePersistenceAdapter
        implements ProfessionalServiceRepositoryPort {

    private final SpringDataProfessionalServiceRepository repository;

    public ProfessionalServicePersistenceAdapter(
            SpringDataProfessionalServiceRepository repository
    ) {
        this.repository = repository;
    }

    @Override
    public ProfessionalService save(ProfessionalService association) {
        return repository.saveAndFlush(
                new ProfessionalServiceJpaEntity(association)
        ).toDomain();
    }

    @Override
    public List<ProfessionalService> findAllByTenantIdAndProfessionalId(
            UUID tenantId,
            UUID professionalId
    ) {
        return repository
                .findAllByIdTenantIdAndIdProfessionalId(
                        tenantId, professionalId
                )
                .stream()
                .map(ProfessionalServiceJpaEntity::toDomain)
                .toList();
    }

    @Override
    public boolean exists(
            UUID tenantId,
            UUID professionalId,
            UUID serviceId
    ) {
        return repository.existsById(
                new ProfessionalServiceId(
                        tenantId, professionalId, serviceId
                )
        );
    }

    @Override
    public void delete(
            UUID tenantId,
            UUID professionalId,
            UUID serviceId
    ) {
        repository.deleteById(
                new ProfessionalServiceId(
                        tenantId, professionalId, serviceId
                )
        );
    }
}
