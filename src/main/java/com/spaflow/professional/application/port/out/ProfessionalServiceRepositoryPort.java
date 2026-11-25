package com.spaflow.professional.application.port.out;

import com.spaflow.professional.domain.model.ProfessionalService;

import java.util.List;
import java.util.UUID;

public interface ProfessionalServiceRepositoryPort {

    ProfessionalService save(ProfessionalService association);

    List<ProfessionalService> findAllByTenantIdAndProfessionalId(
            UUID tenantId, UUID professionalId
    );

    boolean exists(
            UUID tenantId, UUID professionalId, UUID serviceId
    );

    void delete(
            UUID tenantId, UUID professionalId, UUID serviceId
    );
}
