package com.spaflow.tenant.application.port.in;

import com.spaflow.tenant.domain.model.TenantDomain;

import java.util.List;
import java.util.UUID;

public interface ManageTenantDomainsUseCase {

    TenantDomain register(UUID tenantId, String hostname);

    List<TenantDomain> list(UUID tenantId);
}
