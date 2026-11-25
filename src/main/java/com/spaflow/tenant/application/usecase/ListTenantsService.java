package com.spaflow.tenant.application.usecase;

import com.spaflow.tenant.application.model.TenantPage;
import com.spaflow.tenant.application.port.in.ListTenantsUseCase;
import com.spaflow.tenant.application.port.out.TenantRepositoryPort;
import com.spaflow.tenant.domain.model.Tenant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ListTenantsService implements ListTenantsUseCase {

    private final TenantRepositoryPort tenantRepository;

    public ListTenantsService(TenantRepositoryPort tenantRepository) {
        this.tenantRepository = tenantRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public TenantPage<Tenant> execute(int page, int size) {

        if (page < 0) {
            throw new IllegalArgumentException(
                    "A página não pode ser negativa."
            );
        }

        if (size < 1 || size > 100) {
            throw new IllegalArgumentException(
                    "O tamanho da página deve estar entre 1 e 100."
            );
        }

        return tenantRepository.findAll(page, size);
    }
}