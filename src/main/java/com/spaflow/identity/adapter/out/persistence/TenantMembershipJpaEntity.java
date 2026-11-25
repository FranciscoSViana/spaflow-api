package com.spaflow.identity.adapter.out.persistence;

import com.spaflow.identity.domain.model.MembershipStatus;
import com.spaflow.identity.domain.model.TenantMembership;
import com.spaflow.identity.domain.model.TenantRole;
import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "tenant_memberships")
public class TenantMembershipJpaEntity {

    @Id
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false, length = 30)
    private TenantRole role;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private MembershipStatus status;

    @Column(name = "created_at", nullable = false,
            updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected TenantMembershipJpaEntity() {
    }

    public static TenantMembershipJpaEntity fromDomain(
            TenantMembership membership
    ) {
        TenantMembershipJpaEntity entity =
                new TenantMembershipJpaEntity();

        entity.id = membership.id();
        entity.tenantId = membership.tenantId();
        entity.userId = membership.userId();
        entity.role = membership.role();
        entity.status = membership.status();
        entity.createdAt = membership.createdAt();
        entity.updatedAt = membership.updatedAt();

        return entity;
    }

    public TenantMembership toDomain() {
        return new TenantMembership(
                id,
                tenantId,
                userId,
                role,
                status,
                createdAt,
                updatedAt
        );
    }

    public UUID getId() {
        return id;
    }
}
