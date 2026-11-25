package com.spaflow.tenant.adapter.out.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface SpringDataTenantSettingsRepository extends JpaRepository<TenantSettingsJpaEntity, UUID> {
}
