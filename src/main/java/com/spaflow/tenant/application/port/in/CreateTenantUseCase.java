
package com.spaflow.tenant.application.port.in;

import com.spaflow.tenant.domain.model.Tenant;

public interface CreateTenantUseCase {

    Tenant execute(
            String name,
            String slug,
            String timezone
    );
}
