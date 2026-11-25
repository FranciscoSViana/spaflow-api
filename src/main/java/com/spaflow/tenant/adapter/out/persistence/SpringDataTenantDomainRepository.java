
package com.spaflow.tenant.adapter.out.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface SpringDataTenantDomainRepository extends JpaRepository<TenantDomainJpaEntity, UUID> {

    boolean existsByHostname(String hostname);

    List<TenantDomainJpaEntity> findByTenantIdOrderByCreatedAtAsc(UUID tenantId);
}
