package com.spaflow.identity.adapter.out.persistence;

import com.spaflow.identity.domain.model.RefreshSession;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;

import java.sql.Types;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "refresh_sessions")
public class RefreshSessionJpaEntity {

    @Id
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "family_id", nullable = false)
    private UUID familyId;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "tenant_id")
    private UUID tenantId;

    @JdbcTypeCode(Types.CHAR)
    @Column(name = "token_hash", nullable = false,
            columnDefinition = "char(64)", length = 64)
    private String tokenHash;

    @Column(name = "created_at", nullable = false,
            updatable = false)
    private Instant createdAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    @Column(name = "replaced_by_session_id")
    private UUID replacedBySessionId;

    protected RefreshSessionJpaEntity() {
    }

    public static RefreshSessionJpaEntity fromDomain(
            RefreshSession session
    ) {
        RefreshSessionJpaEntity entity =
                new RefreshSessionJpaEntity();

        entity.id = session.id();
        entity.familyId = session.familyId();
        entity.userId = session.userId();
        entity.tenantId = session.tenantId();
        entity.tokenHash = session.tokenHash();
        entity.createdAt = session.createdAt();
        entity.expiresAt = session.expiresAt();
        entity.revokedAt = session.revokedAt();
        entity.replacedBySessionId =
                session.replacedBySessionId();

        return entity;
    }

    public RefreshSession toDomain() {
        return new RefreshSession(
                id,
                familyId,
                userId,
                tenantId,
                tokenHash,
                createdAt,
                expiresAt,
                revokedAt,
                replacedBySessionId
        );
    }

    public UUID getId() {
        return id;
    }
}
