package com.spaflow.tenant.application.usecase;

import com.spaflow.tenant.application.exception.TenantAlreadyExistsException;
import com.spaflow.tenant.application.exception.TenantNotFoundException;
import com.spaflow.tenant.application.port.in.CreateTenantUseCase;
import com.spaflow.tenant.application.port.in.GetTenantUseCase;
import com.spaflow.tenant.application.port.out.TenantAccessProvisioningPort;
import com.spaflow.tenant.application.port.out.TenantRepositoryPort;
import com.spaflow.tenant.domain.model.Tenant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class TenantApplicationService
        implements CreateTenantUseCase, GetTenantUseCase {

    private final TenantRepositoryPort repository;
    private final TenantAccessProvisioningPort accessProvisioning;

    public TenantApplicationService(
            TenantRepositoryPort repository,
            TenantAccessProvisioningPort accessProvisioning
    ) {
        this.repository = repository;
        this.accessProvisioning = accessProvisioning;
    }

    @Override
    @Transactional
    public Tenant execute(
            String name,
            String slug,
            String timezone
    ) {
        Tenant tenant = Tenant.create(
                name,
                slug,
                timezone
        );

        if (repository.existsBySlug(tenant.getSlug())) {
            throw new TenantAlreadyExistsException(
                    tenant.getSlug()
            );
        }

        Tenant saved = repository.save(tenant);

        accessProvisioning.provision(saved.getId());

        return saved;
    }

    @Override
    @Transactional(readOnly = true)
    public Tenant execute(UUID id) {
        return repository.findById(id)
                .orElseThrow(
                        () -> new TenantNotFoundException(id)
                );
    }
}
