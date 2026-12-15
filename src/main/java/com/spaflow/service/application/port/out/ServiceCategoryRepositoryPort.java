package com.spaflow.service.application.port.out;

import com.spaflow.service.domain.model.ServiceCategory;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ServiceCategoryRepositoryPort {

    ServiceCategory save(ServiceCategory category);

    Optional<ServiceCategory> findByIdAndTenantId(
            UUID id,
            UUID tenantId
    );

    boolean existsByTenantIdAndNameIgnoreCase(
            UUID tenantId,
            String name
    );

    boolean existsByTenantIdAndNameIgnoreCaseAndIdNot(
            UUID tenantId,
            String name,
            UUID id
    );

    List<ServiceCategory> findAllByTenantId(
            UUID tenantId
    );
}
