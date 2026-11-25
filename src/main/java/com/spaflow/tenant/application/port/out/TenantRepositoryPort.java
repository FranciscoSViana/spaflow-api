package com.spaflow.tenant.application.port.out;

import com.spaflow.tenant.application.model.TenantPage;
import com.spaflow.tenant.domain.model.Tenant;

import java.util.Optional;
import java.util.UUID;

public interface TenantRepositoryPort {

    Tenant save(Tenant tenant);

    Optional<Tenant> findById(UUID id);

    boolean existsBySlug(String slug);

    TenantPage<Tenant> findAll(int page, int size);
}
