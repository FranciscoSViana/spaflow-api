package com.spaflow.tenant.adapter.out.persistence;

import com.spaflow.tenant.application.port.out.TenantSettingsRepositoryPort;
import com.spaflow.tenant.domain.model.TenantSettings;

import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public class TenantSettingsPersistenceAdapter
        implements TenantSettingsRepositoryPort {

    private final SpringDataTenantSettingsRepository repository;

    public TenantSettingsPersistenceAdapter(
            SpringDataTenantSettingsRepository repository
    ) {
        this.repository = repository;
    }

    @Override
    public Optional<TenantSettings> findByTenantId(UUID tenantId) {
        return repository.findById(tenantId)
                .map(TenantSettingsJpaEntity::toDomain);
    }

    @Override
    public TenantSettings save(TenantSettings settings) {
        TenantSettingsJpaEntity entity = repository
                .findById(settings.tenantId())
                .orElseGet(
                        () -> new TenantSettingsJpaEntity(settings)
                );

        entity.update(settings);

        return repository.saveAndFlush(entity).toDomain();
    }
}
