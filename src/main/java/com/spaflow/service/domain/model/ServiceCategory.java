package com.spaflow.service.domain.model;

import com.spaflow.service.domain.exception.ServiceDomainException;

import java.time.Instant;
import java.util.UUID;

public record ServiceCategory(
        UUID id,
        UUID tenantId,
        String name,
        String description,
        boolean active,
        Instant createdAt,
        Instant updatedAt
) {
    public ServiceCategory {
        if (id == null || tenantId == null
                || createdAt == null || updatedAt == null) {
            throw new ServiceDomainException(
                    "Identificação ou datas da categoria inválidas."
            );
        }

        if (name == null || name.isBlank()) {
            throw new ServiceDomainException(
                    "O nome da categoria é obrigatório."
            );
        }

        name = name.trim().replaceAll("\\s+", " ");

        if (name.length() > 100) {
            throw new ServiceDomainException(
                    "O nome da categoria deve ter até 100 caracteres."
            );
        }

        description = description == null
                || description.isBlank()
                ? null
                : description.trim();

        if (description != null && description.length() > 500) {
            throw new ServiceDomainException(
                    "A descrição deve ter até 500 caracteres."
            );
        }
    }

    public static ServiceCategory create(
            UUID tenantId,
            String name,
            String description
    ) {
        Instant now = Instant.now();

        return new ServiceCategory(
                UUID.randomUUID(),
                tenantId,
                name,
                description,
                true,
                now,
                now
        );
    }
}
