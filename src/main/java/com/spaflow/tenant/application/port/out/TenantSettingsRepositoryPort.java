package com.spaflow.tenant.application.port.out;

import com.spaflow.tenant.domain.model.TenantSettings;

import java.util.Optional;
import java.util.UUID;

public interface TenantSettingsRepositoryPort {

    Optional<TenantSettings> findByTenantId(UUID tenantId);

    TenantSettings save(TenantSettings settings);
}
