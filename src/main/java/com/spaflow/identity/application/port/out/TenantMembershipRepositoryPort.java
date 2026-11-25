package com.spaflow.identity.application.port.out;

import com.spaflow.identity.domain.model.TenantMembership;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TenantMembershipRepositoryPort {

    TenantMembership save(TenantMembership membership);

    Optional<TenantMembership> findByTenantIdAndUserId(UUID tenantId, UUID userId);

    List<TenantMembership> findByUserId(UUID userId);

    List<TenantMembership> findByTenantId(UUID tenantId);
}
