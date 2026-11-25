
package com.spaflow.tenant.application.port.in;

import com.spaflow.tenant.domain.model.Tenant;

import java.util.UUID;

public interface GetTenantUseCase {

    Tenant execute(UUID id);
}
