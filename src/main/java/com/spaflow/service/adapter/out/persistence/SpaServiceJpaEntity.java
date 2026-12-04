package com.spaflow.service.adapter.out.persistence;

import com.spaflow.service.domain.model.ServiceStatus;
import com.spaflow.service.domain.model.SpaService;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "spa_services")
public class SpaServiceJpaEntity {

    @Id
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "category_id", nullable = false)
    private UUID categoryId;

    @Column(nullable = false, length = 150)
    private String name;

    @Column(columnDefinition = "text")
    private String description;

    @Column(name = "duration_minutes", nullable = false)
    private int durationMinutes;

    @Column(name = "buffer_before_minutes", nullable = false)
    private int bufferBeforeMinutes;

    @Column(name = "buffer_after_minutes", nullable = false)
    private int bufferAfterMinutes;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal price;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ServiceStatus status;

    @Column(name = "public_visible", nullable = false)
    private boolean publicVisible;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected SpaServiceJpaEntity() {
    }

    public SpaServiceJpaEntity(SpaService service) {
        id = service.id();
        tenantId = service.tenantId();
        createdAt = service.createdAt();

        update(service);
    }

    public void update(SpaService service) {

        if (!id.equals(service.id())
                || !tenantId.equals(service.tenantId())) {

            throw new IllegalArgumentException(
                    "Não é permitido alterar a identidade do serviço."
            );
        }

        categoryId = service.categoryId();
        name = service.name();
        description = service.description();
        durationMinutes = service.durationMinutes();

        bufferBeforeMinutes = service.bufferBeforeMinutes();
        bufferAfterMinutes = service.bufferAfterMinutes();

        price = service.price();
        status = service.status();
        publicVisible = service.publicVisible();
        updatedAt = service.updatedAt();
    }

    public SpaService toDomain() {

        return new SpaService(
                id,
                tenantId,
                categoryId,
                name,
                description,
                durationMinutes,
                bufferBeforeMinutes,
                bufferAfterMinutes,
                price,
                status,
                publicVisible,
                createdAt,
                updatedAt
        );
    }
}
