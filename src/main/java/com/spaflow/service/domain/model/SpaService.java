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
        int bufferBeforeMinutes,
        int bufferAfterMinutes,
        BigDecimal price,
        ServiceStatus status,
        Instant createdAt,
        Instant updatedAt
) {

    private static final int MAX_BUFFER_MINUTES = 240;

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

        validateBuffer(
                bufferBeforeMinutes,
                "Buffer anterior"
        );

        validateBuffer(
                bufferAfterMinutes,
                "Buffer posterior"
        );

        if (price == null || price.signum() < 0
                || price.scale() > 2
                || price.compareTo(
                new BigDecimal("9999999999.99")
        ) > 0) {

            throw new ServiceDomainException(
                    "Preço inválido. Utilize um valor não negativo " +
                            "com até duas casas decimais."
            );
        }

        price = price.setScale(
                2,
                RoundingMode.UNNECESSARY
        );
    }

    private static void validateBuffer(
            int minutes,
            String field
    ) {
        if (minutes < 0 || minutes > MAX_BUFFER_MINUTES) {
            throw new ServiceDomainException(
                    field + " deve estar entre 0 e "
                            + MAX_BUFFER_MINUTES + " minutos."
            );
        }
    }

    public static SpaService create(
            UUID tenantId,
            UUID categoryId,
            String name,
            String description,
            int durationMinutes,
            int bufferBeforeMinutes,
            int bufferAfterMinutes,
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
                bufferBeforeMinutes,
                bufferAfterMinutes,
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
            int bufferBeforeMinutes,
            int bufferAfterMinutes,
            BigDecimal price
    ) {
        return new SpaService(
                id,
                tenantId,
                categoryId,
                name,
                description,
                durationMinutes,
                bufferBeforeMinutes,
                bufferAfterMinutes,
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
                bufferBeforeMinutes,
                bufferAfterMinutes,
                price,
                newStatus,
                createdAt,
                Instant.now()
        );
    }

    public int totalOccupiedMinutes() {
        return Math.addExact(
                durationMinutes,
                Math.addExact(
                        bufferBeforeMinutes,
                        bufferAfterMinutes
                )
        );
    }
}
