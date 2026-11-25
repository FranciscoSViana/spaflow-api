package com.spaflow.professional.application.port.out;

import com.spaflow.professional.domain.model.Professional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.Optional;
import java.util.UUID;

public interface ProfessionalRepositoryPort {

    Professional save(Professional professional);

    Optional<Professional> findByIdAndTenantId(
            UUID id, UUID tenantId
    );

    Page<Professional> findAllByTenantId(
            UUID tenantId, Pageable pageable
    );
}
