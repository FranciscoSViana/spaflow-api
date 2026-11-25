package com.spaflow.service.application.port.out;

import com.spaflow.service.domain.model.SpaService;
import com.spaflow.service.domain.model.ServiceStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.Optional;
import java.util.UUID;

public interface SpaServiceRepositoryPort {

    SpaService save(SpaService service);

    Optional<SpaService> findByIdAndTenantId(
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

    Page<SpaService> search(
            UUID tenantId,
            String search,
            UUID categoryId,
            ServiceStatus status,
            Pageable pageable
    );
}
