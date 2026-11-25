
package com.spaflow.tenant.domain.model;

import com.spaflow.tenant.domain.exception.TenantDomainException;

import java.net.IDN;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

public record TenantDomain(
        UUID id,
        UUID tenantId,
        String hostname,
        boolean primary,
        Instant verifiedAt,
        Instant createdAt
) {
    public TenantDomain {
        if (id == null || tenantId == null || createdAt == null) {
            throw new TenantDomainException(
                    "Identificação do domínio inválida."
            );
        }

        hostname = normalizeHostname(hostname);
    }

    public static TenantDomain create(
            UUID tenantId,
            String hostname
    ) {
        return new TenantDomain(
                UUID.randomUUID(),
                tenantId,
                hostname,
                false,
                null,
                Instant.now()
        );
    }

    private static String normalizeHostname(String value) {
        if (value == null || value.isBlank()) {
            throw new TenantDomainException(
                    "Hostname obrigatório."
            );
        }

        String normalized = value.trim()
                .toLowerCase(Locale.ROOT);

        if (normalized.contains("://")
                || normalized.contains("/")
                || normalized.contains(":")
                || normalized.contains("@")
                || normalized.endsWith(".")) {
            throw new TenantDomainException(
                    "Informe apenas o hostname, sem protocolo ou porta."
            );
        }

        try {
            normalized = IDN.toASCII(
                    normalized,
                    IDN.USE_STD3_ASCII_RULES
            ).toLowerCase(Locale.ROOT);
        } catch (IllegalArgumentException exception) {
            throw new TenantDomainException(
                    "Hostname inválido."
            );
        }

        if (normalized.length() > 253
                || !normalized.contains(".")
                || !normalized.matches(
                "^[a-z0-9-]+(\\.[a-z0-9-]+)+$"
        )) {
            throw new TenantDomainException(
                    "Hostname inválido."
            );
        }

        for (String label : normalized.split("\\.")) {
            if (label.length() > 63
                    || label.startsWith("-")
                    || label.endsWith("-")) {
                throw new TenantDomainException(
                        "Hostname inválido."
                );
            }
        }

        return normalized;
    }
}
