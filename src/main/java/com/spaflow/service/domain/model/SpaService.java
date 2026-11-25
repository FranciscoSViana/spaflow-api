package com.spaflow.service.domain.model;

import com.spaflow.service.domain.exception.ServiceDomainException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.UUID;

public record SpaService(
        UUID id,
        UUID tenantId,
        UUID categoryId,
        String name,
        String description,
        int durationMinutes,
        BigDecimal price,
        ServiceStatus status,
        Instant createdAt,
        Instant updatedAt
) {
    public SpaService {
        if (id == null || tenantId == null || categoryId == null
                || status == null || createdAt == null
                || updatedAt == null) {
            throw new ServiceDomainException(
                    "Dados obrigatórios do serviço não informados."
            );
        }

        if (name == null || name.isBlank()) {
            throw new ServiceDomainException(
                    "O nome do serviço é obrigatório."
            );
        }

        name = name.trim().replaceAll("\\s+", " ");

        if (name.length() > 150) {
            throw new ServiceDomainException(
                    "O nome do serviço deve ter até 150 caracteres."
            );
        }

        description = description == null || description.isBlank()
                ? null
                : description.trim();

        if (durationMinutes < 5 || durationMinutes > 1440) {
            throw new ServiceDomainException(
                    "A duração deve estar entre 5 e 1440 minutos."
            );
        }

        if (price == null || price.signum() < 0
                || price.scale() > 2
                || price.compareTo(new BigDecimal("9999999999.99")) > 0) {
            throw new ServiceDomainException(
                    "Preço inválido. Utilize um valor não negativo com até duas casas decimais."
            );
        }

        price = price.setScale(2, RoundingMode.UNNECESSARY);
    }

    public static SpaService create(
            UUID tenantId,
            UUID categoryId,
            String name,
            String description,
            int durationMinutes,
            BigDecimal price
    ) {
        Instant now = Instant.now();

        return new SpaService(
                UUID.randomUUID(),
                tenantId,
                categoryId,
                name,
                description,
                durationMinutes,
                price,
                ServiceStatus.ACTIVE,
                now,
                now
        );
    }

    public SpaService update(
            UUID categoryId,
            String name,
            String description,
            int durationMinutes,
            BigDecimal price
    ) {
        return new SpaService(
                id,
                tenantId,
                categoryId,
                name,
                description,
                durationMinutes,
                price,
                status,
                createdAt,
                Instant.now()
        );
    }

    public SpaService changeStatus(ServiceStatus newStatus) {
        return new SpaService(
                id,
                tenantId,
                categoryId,
                name,
                description,
                durationMinutes,
                price,
                newStatus,
                createdAt,
                Instant.now()
        );
    }
}
