package com.spaflow.tenant.adapter.out.persistence;

import com.spaflow.tenant.domain.model.TenantDomain;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "tenant_domains")
public class TenantDomainJpaEntity {

    @Id
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "hostname", nullable = false, length = 253)
    private String hostname;

    @Column(name = "is_primary", nullable = false)
    private boolean primary;

    @Column(name = "verified_at")
    private Instant verifiedAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected TenantDomainJpaEntity() {
    }

    public TenantDomainJpaEntity(TenantDomain domain) {
        this.id = domain.id();
        this.tenantId = domain.tenantId();
        this.hostname = domain.hostname();
        this.primary = domain.primary();
        this.verifiedAt = domain.verifiedAt();
        this.createdAt = domain.createdAt();
    }

    public TenantDomain toDomain() {
        return new TenantDomain(
                id,
                tenantId,
                hostname,
                primary,
                verifiedAt,
                createdAt
        );
    }
}
