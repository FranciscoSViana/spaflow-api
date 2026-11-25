package com.spaflow.service.adapter.out.persistence;

import com.spaflow.service.domain.model.ServiceStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface SpringDataSpaServiceRepository
        extends JpaRepository<SpaServiceJpaEntity, UUID> {

    Optional<SpaServiceJpaEntity> findByIdAndTenantId(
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

    @Query("""
            SELECT s
            FROM SpaServiceJpaEntity s
            WHERE s.tenantId = :tenantId
              AND (
                  :search = ''
                  OR LOWER(s.name) LIKE LOWER(
                      CONCAT('%', :search, '%')
                  )
              )
              AND (
                  :categoryId IS NULL
                  OR s.categoryId = :categoryId
              )
              AND (
                  :status IS NULL
                  OR s.status = :status
              )
            """)
    Page<SpaServiceJpaEntity> search(
            @Param("tenantId") UUID tenantId,
            @Param("search") String search,
            @Param("categoryId") UUID categoryId,
            @Param("status") ServiceStatus status,
            Pageable pageable
    );
}
