package com.spaflow.tenant.application.usecase;

import com.spaflow.tenant.application.exception.TenantNotFoundException;
import com.spaflow.tenant.application.exception.TenantSettingsNotFoundException;
import com.spaflow.tenant.application.port.in.ManageTenantSettingsUseCase;
import com.spaflow.tenant.application.port.out.TenantRepositoryPort;
import com.spaflow.tenant.application.port.out.TenantSettingsRepositoryPort;
import com.spaflow.tenant.domain.model.TenantSettings;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class TenantSettingsApplicationService
        implements ManageTenantSettingsUseCase {

    private final TenantRepositoryPort tenantRepository;
    private final TenantSettingsRepositoryPort settingsRepository;

    public TenantSettingsApplicationService(
            TenantRepositoryPort tenantRepository,
            TenantSettingsRepositoryPort settingsRepository
    ) {
        this.tenantRepository = tenantRepository;
        this.settingsRepository = settingsRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public TenantSettings get(UUID tenantId) {
        ensureTenantExists(tenantId);

        return settingsRepository.findByTenantId(tenantId)
                .orElseThrow(
                        () -> new TenantSettingsNotFoundException(tenantId)
                );
    }

    @Override
    @Transactional
    public TenantSettings save(TenantSettings settings) {
        ensureTenantExists(settings.tenantId());

        return settingsRepository.save(settings);
    }

    private void ensureTenantExists(UUID tenantId) {
        if (tenantRepository.findById(tenantId).isEmpty()) {
            throw new TenantNotFoundException(tenantId);
        }
    }
}
