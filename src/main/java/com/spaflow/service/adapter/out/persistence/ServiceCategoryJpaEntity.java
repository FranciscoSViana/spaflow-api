package com.spaflow.service.adapter.out.persistence;

import com.spaflow.service.domain.model.ServiceCategory;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "service_categories")
public class ServiceCategoryJpaEntity {

    @Id
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(length = 500)
    private String description;

    @Column(nullable = false)
    private boolean active;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected ServiceCategoryJpaEntity() {
    }

    public ServiceCategoryJpaEntity(ServiceCategory category) {
        id = category.id();
        tenantId = category.tenantId();
        name = category.name();
        description = category.description();
        active = category.active();
        createdAt = category.createdAt();
        updatedAt = category.updatedAt();
    }

    public ServiceCategory toDomain() {
        return new ServiceCategory(
                id, tenantId, name, description,
                active, createdAt, updatedAt
        );
    }
}
