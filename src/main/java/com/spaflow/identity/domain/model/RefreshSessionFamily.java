package com.spaflow.identity.domain.model;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record RefreshSessionFamily(
        UUID id,
        UUID userId,
        UUID tenantId,
        Instant createdAt,
        Instant revokedAt,
        String revocationReason,
        AuthenticationContext authenticationContext
) {

    public RefreshSessionFamily {

        Objects.requireNonNull(id, "ID obrigatório");
        Objects.requireNonNull(userId, "Usuário obrigatório");
        Objects.requireNonNull(createdAt, "Criação obrigatória");

        Objects.requireNonNull(
                authenticationContext,
                "Contexto obrigatório"
        );

        if ((revokedAt == null)
                != (revocationReason == null)) {

            throw new IllegalArgumentException(
                    "Revogação e motivo devem ser informados juntos"
            );
        }

        if (authenticationContext
                == AuthenticationContext.TENANT
                && tenantId == null) {

            throw new IllegalArgumentException(
                    "Sessão administrativa exige tenant"
            );
        }

        if (authenticationContext
                != AuthenticationContext.TENANT
                && tenantId != null) {

            throw new IllegalArgumentException(
                    "Sessão global não admite tenant"
            );
        }
    }

    public RefreshSessionFamily(
            UUID id,
            UUID userId,
            UUID tenantId,
            Instant createdAt,
            Instant revokedAt,
            String revocationReason
    ) {

        this(
                id,
                userId,
                tenantId,
                createdAt,
                revokedAt,
                revocationReason,
                tenantId == null
                        ? AuthenticationContext.PLATFORM
                        : AuthenticationContext.TENANT
        );
    }

    public static RefreshSessionFamily create(
            UUID userId,
            UUID tenantId,
            Instant now
    ) {

        return create(
                userId,
                tenantId,
                tenantId == null
                        ? AuthenticationContext.PLATFORM
                        : AuthenticationContext.TENANT,
                now
        );
    }

    public static RefreshSessionFamily create(
            UUID userId,
            UUID tenantId,
            AuthenticationContext authenticationContext,
            Instant now
    ) {

        return new RefreshSessionFamily(
                UUID.randomUUID(),
                userId,
                tenantId,
                now,
                null,
                null,
                authenticationContext
        );
    }

    public boolean isActive() {

        return revokedAt == null;
    }

    public boolean belongsToContext(
            AuthenticationContext requestedContext
    ) {

        return authenticationContext == requestedContext;
    }

    public RefreshSessionFamily revoke(
            Instant now,
            String reason
    ) {

        if (!isActive()) {
            return this;
        }

        Objects.requireNonNull(now);
        Objects.requireNonNull(reason);

        return new RefreshSessionFamily(
                id,
                userId,
                tenantId,
                createdAt,
                now,
                reason,
                authenticationContext
        );
    }
}
