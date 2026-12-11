package com.spaflow.identity.adapter.out.persistence;

import com.spaflow.identity.domain.model.AuthenticationContext;
import com.spaflow.identity.domain.model.RefreshSessionFamily;
import jakarta.persistence.*;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "refresh_session_families")
public class RefreshSessionFamilyJpaEntity {

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "tenant_id")
    private UUID tenantId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    @Column(name = "revocation_reason", length = 30)
    private String revocationReason;

    @Enumerated(EnumType.STRING)
    @Column(
            name = "authentication_context",
            nullable = false,
            length = 16,
            updatable = false
    )
    private AuthenticationContext authenticationContext;

    protected RefreshSessionFamilyJpaEntity() {
    }

    public static RefreshSessionFamilyJpaEntity fromDomain(
            RefreshSessionFamily family
    ) {

        Objects.requireNonNull(family);

        RefreshSessionFamilyJpaEntity entity =
                new RefreshSessionFamilyJpaEntity();

        entity.id = family.id();
        entity.userId = family.userId();
        entity.tenantId = family.tenantId();
        entity.createdAt = family.createdAt();
        entity.revokedAt = family.revokedAt();
        entity.revocationReason = family.revocationReason();

        entity.authenticationContext =
                family.authenticationContext();

        return entity;
    }

    public RefreshSessionFamily toDomain() {

        return new RefreshSessionFamily(
                id,
                userId,
                tenantId,
                createdAt,
                revokedAt,
                revocationReason,
                authenticationContext
        );
    }
}
