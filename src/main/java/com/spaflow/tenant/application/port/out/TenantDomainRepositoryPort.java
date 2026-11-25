package com.spaflow.tenant.application.port.out;

import com.spaflow.tenant.domain.model.TenantDomain;

import java.util.List;
import java.util.UUID;

public interface TenantDomainRepositoryPort {

    boolean existsByHostname(String hostname);

    TenantDomain save(TenantDomain domain);

    List<TenantDomain> findByTenantId(UUID tenantId);
}
