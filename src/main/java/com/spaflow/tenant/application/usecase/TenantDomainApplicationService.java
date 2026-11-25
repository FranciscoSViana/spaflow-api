package com.spaflow.tenant.application.usecase;

import com.spaflow.tenant.application.exception.TenantDomainAlreadyExistsException;
import com.spaflow.tenant.application.exception.TenantNotFoundException;
import com.spaflow.tenant.application.port.in.ManageTenantDomainsUseCase;
import com.spaflow.tenant.application.port.out.TenantDomainRepositoryPort;
import com.spaflow.tenant.application.port.out.TenantRepositoryPort;
import com.spaflow.tenant.domain.model.TenantDomain;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
public class TenantDomainApplicationService
        implements ManageTenantDomainsUseCase {

    private final TenantRepositoryPort tenantRepository;
    private final TenantDomainRepositoryPort domainRepository;

    public TenantDomainApplicationService(
            TenantRepositoryPort tenantRepository,
            TenantDomainRepositoryPort domainRepository
    ) {
        this.tenantRepository = tenantRepository;
        this.domainRepository = domainRepository;
    }

    @Override
    @Transactional
    public TenantDomain register(
            UUID tenantId,
            String hostname
    ) {
        ensureTenantExists(tenantId);

        TenantDomain domain = TenantDomain.create(
                tenantId,
                hostname
        );

        if (domainRepository.existsByHostname(domain.hostname())) {
            throw new TenantDomainAlreadyExistsException(
                    domain.hostname()
            );
        }

        return domainRepository.save(domain);
    }

    @Override
    @Transactional(readOnly = true)
    public List<TenantDomain> list(UUID tenantId) {
        ensureTenantExists(tenantId);

        return domainRepository.findByTenantId(tenantId);
    }

    private void ensureTenantExists(UUID tenantId) {
        if (tenantRepository.findById(tenantId).isEmpty()) {
            throw new TenantNotFoundException(tenantId);
        }
    }
}
