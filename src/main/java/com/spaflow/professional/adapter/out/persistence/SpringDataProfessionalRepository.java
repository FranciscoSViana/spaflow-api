package com.spaflow.professional.adapter.out.persistence;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface SpringDataProfessionalRepository
        extends JpaRepository<ProfessionalJpaEntity, UUID> {

    Optional<ProfessionalJpaEntity> findByIdAndTenantId(
            UUID id, UUID tenantId
    );

    Page<ProfessionalJpaEntity> findAllByTenantId(
            UUID tenantId, Pageable pageable
    );
}
