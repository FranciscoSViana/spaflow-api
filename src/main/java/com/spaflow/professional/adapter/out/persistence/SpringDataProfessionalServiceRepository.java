package com.spaflow.professional.adapter.out.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface SpringDataProfessionalServiceRepository
        extends JpaRepository<
        ProfessionalServiceJpaEntity,
        ProfessionalServiceId
        > {

    List<ProfessionalServiceJpaEntity>
    findAllByIdTenantIdAndIdProfessionalId(
            UUID tenantId,
            UUID professionalId
    );
}
