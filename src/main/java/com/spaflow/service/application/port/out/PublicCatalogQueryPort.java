package com.spaflow.service.application.port.out;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public interface PublicCatalogQueryPort {

    record PublicService(
            UUID id,
            String name,
            String description,
            String category,
            int durationMinutes,
            BigDecimal price
    ) {
    }

    record PublicProfessional(
            UUID id,
            String fullName,
            String biography,
            UUID serviceId,
            BigDecimal price,
            int durationMinutes
    ) {
    }

    List<PublicService> findServices(UUID tenantId);

    List<PublicProfessional> findProfessionals(
            UUID tenantId,
            UUID serviceId
    );
}
