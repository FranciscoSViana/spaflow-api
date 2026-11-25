package com.spaflow.identity.domain.model;

import com.spaflow.identity.domain.exception.IdentityDomainException;

import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

public record User(
        UUID id,
        String email,
        String passwordHash,
        String fullName,
        UserStatus status,
        Instant emailVerifiedAt,
        Instant createdAt,
        Instant updatedAt
) {

    public User {
        if (id == null) {
            throw new IdentityDomainException(
                    "Identificador do usuário obrigatório."
            );
        }

        email = normalizeEmail(email);

        if (passwordHash == null || passwordHash.isBlank()) {
            throw new IdentityDomainException(
                    "Hash da senha obrigatório."
            );
        }

        if (fullName == null || fullName.isBlank()
                || fullName.trim().length() > 150) {
            throw new IdentityDomainException(
                    "Nome completo inválido."
            );
        }

        fullName = fullName.trim();

        if (status == null) {
            throw new IdentityDomainException(
                    "Status do usuário obrigatório."
            );
        }

        if (createdAt == null || updatedAt == null) {
            throw new IdentityDomainException(
                    "Datas de auditoria obrigatórias."
            );
        }
    }

    public static User create(
            String email,
            String passwordHash,
            String fullName
    ) {
        Instant now = Instant.now();

        return new User(
                UUID.randomUUID(),
                email,
                passwordHash,
                fullName,
                UserStatus.ACTIVE,
                null,
                now,
                now
        );
    }

    public boolean canAuthenticate() {
        return status.canAuthenticate();
    }

    private static String normalizeEmail(String email) {
        if (email == null || email.isBlank()) {
            throw new IdentityDomainException(
                    "E-mail obrigatório."
            );
        }

        String normalized = email.trim()
                .toLowerCase(Locale.ROOT);

        if (normalized.length() > 254
                || !normalized.matches(
                "^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$"
        )) {
            throw new IdentityDomainException(
                    "Formato de e-mail inválido."
            );
        }

        return normalized;
    }
}
