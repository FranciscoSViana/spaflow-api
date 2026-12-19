package com.spaflow.customer.adapter.out.persistence;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface SpringDataCustomerRepository
        extends JpaRepository<CustomerJpaEntity, UUID> {

    Optional<CustomerJpaEntity> findByIdAndTenantId(
            UUID id,
            UUID tenantId
    );

    boolean existsByTenantIdAndPhone(
            UUID tenantId,
            String phone
    );

    boolean existsByTenantIdAndPhoneAndIdNot(
            UUID tenantId,
            String phone,
            UUID id
    );

    @Query(
            value = """
                    SELECT c
                    FROM CustomerJpaEntity c
                    WHERE c.tenantId = :tenantId
                      AND (
                           :search = ''
                           OR c.recordNumber = :recordNumber
                           OR LOWER(c.fullName) LIKE LOWER(
                               CONCAT('%', :search, '%')
                           )
                           OR c.phone LIKE CONCAT('%', :search, '%')
                           OR LOWER(c.email) LIKE LOWER(
                               CONCAT('%', :search, '%')
                           )
                      )
                    """,
            countQuery = """
                    SELECT COUNT(c)
                    FROM CustomerJpaEntity c
                    WHERE c.tenantId = :tenantId
                      AND (
                           :search = ''
                           OR c.recordNumber = :recordNumber
                           OR LOWER(c.fullName) LIKE LOWER(
                               CONCAT('%', :search, '%')
                           )
                           OR c.phone LIKE CONCAT('%', :search, '%')
                           OR LOWER(c.email) LIKE LOWER(
                               CONCAT('%', :search, '%')
                           )
                      )
                    """
    )
    Page<CustomerJpaEntity> search(
            @Param("tenantId") UUID tenantId,
            @Param("search") String search,
            @Param("recordNumber") Long recordNumber,
            Pageable pageable
    );
}
