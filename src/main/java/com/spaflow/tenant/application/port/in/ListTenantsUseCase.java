package com.spaflow.tenant.application.port.in;

import com.spaflow.tenant.application.model.TenantPage;
import com.spaflow.tenant.domain.model.Tenant;

public interface ListTenantsUseCase {

    TenantPage<Tenant> execute(int page, int size);
}
