package com.spaflow.tenant.application.port.in;

import com.spaflow.tenant.domain.model.TenantSettings;

import java.util.UUID;

public interface ManageTenantSettingsUseCase {

    TenantSettings get(UUID tenantId);

    TenantSettings save(TenantSettings settings);
}
