package com.spaflow.identity.application.port.in;

import com.spaflow.identity.domain.model.AuthenticationContext;
import com.spaflow.identity.domain.model.AuthenticationRole;

import java.util.Objects;
import java.util.UUID;

public record ScopedAuthenticatedIdentity(
        UUID userId,
        UUID tenantId,
        String email,
        String fullName,
        AuthenticationContext context,
        AuthenticationRole role
) {

    public ScopedAuthenticatedIdentity {

        Objects.requireNonNull(
                userId,
                "Usuário obrigatório."
        );

        Objects.requireNonNull(
                context,
                "Contexto obrigatório."
        );

        Objects.requireNonNull(
                role,
                "Papel obrigatório."
        );

        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException(
                    "E-mail obrigatório."
            );
        }

        if (fullName == null || fullName.isBlank()) {
            throw new IllegalArgumentException(
                    "Nome obrigatório."
            );
        }

        if (role.context() != context) {
            throw new IllegalArgumentException(
                    "Papel incompatível com o contexto."
            );
        }

        if (context == AuthenticationContext.TENANT
                && tenantId == null) {

            throw new IllegalArgumentException(
                    "Estabelecimento obrigatório."
            );
        }

        if (context != AuthenticationContext.TENANT
                && tenantId != null) {

            throw new IllegalArgumentException(
                    "O contexto global não admite tenant."
            );
        }
    }

    public static ScopedAuthenticatedIdentity platform(
            UUID userId,
            String email,
            String fullName,
            AuthenticationRole role
    ) {
        return new ScopedAuthenticatedIdentity(
                userId,
                null,
                email,
                fullName,
                AuthenticationContext.PLATFORM,
                role
        );
    }

    public static ScopedAuthenticatedIdentity tenant(
            AuthenticatedIdentity identity
    ) {
        Objects.requireNonNull(identity);

        return new ScopedAuthenticatedIdentity(
                identity.userId(),
                identity.tenantId(),
                identity.email(),
                identity.fullName(),
                AuthenticationContext.TENANT,
                AuthenticationRole.fromTenantRole(
                        identity.role()
                )
        );
    }

    public static ScopedAuthenticatedIdentity customer(
            UUID userId,
            String email,
            String fullName
    ) {
        return new ScopedAuthenticatedIdentity(
                userId,
                null,
                email,
                fullName,
                AuthenticationContext.CUSTOMER,
                AuthenticationRole.CUSTOMER
        );
    }

    @Override
    public String toString() {
        return "ScopedAuthenticatedIdentity[" +
                "userId=" + userId +
                ", tenantId=" + tenantId +
                ", context=" + context +
                ", role=" + role +
                "]";
    }
}
