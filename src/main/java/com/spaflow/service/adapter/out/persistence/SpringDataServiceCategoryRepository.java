package com.spaflow.service.adapter.out.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SpringDataServiceCategoryRepository extends JpaRepository<ServiceCategoryJpaEntity, UUID> {

    Optional<ServiceCategoryJpaEntity> findByIdAndTenantId(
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

    List<ServiceCategoryJpaEntity> findAllByTenantIdOrderByNameAsc(
            UUID tenantId
    );
}
