package com.spaflow.access.domain.model;

import java.util.Objects;

public record SupportGrantPermission(
        String code,
        String description
) {

    public SupportGrantPermission {

        Objects.requireNonNull(code);
        Objects.requireNonNull(description);

        if (code.isBlank()
                || code.length() > 150
                || !code.startsWith("tenant.")) {

            throw new IllegalArgumentException(
                    "Código de permissão de suporte inválido"
            );
        }
    }
}
