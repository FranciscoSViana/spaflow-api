package com.spaflow.access.application.port.in;

import com.spaflow.access.domain.model.TenantEffectivePermissions;
import org.springframework.security.core.Authentication;

public interface GetTenantEffectivePermissionsUseCase {

    TenantEffectivePermissions execute(
            Authentication authentication
    );
}
