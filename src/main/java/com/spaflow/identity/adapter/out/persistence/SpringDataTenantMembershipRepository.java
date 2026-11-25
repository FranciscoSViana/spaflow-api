package com.spaflow.identity.adapter.out.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SpringDataTenantMembershipRepository extends JpaRepository<TenantMembershipJpaEntity, UUID> {

    Optional<TenantMembershipJpaEntity> findByTenantIdAndUserId(UUID tenantId, UUID userId);

    List<TenantMembershipJpaEntity> findByUserId(UUID userId);

    List<TenantMembershipJpaEntity> findByTenantId(UUID tenantId);
}
