package com.spaflow.service.domain.model;

import com.spaflow.service.domain.exception.ServiceDomainException;
import com.spaflow.shared.domain.policy.ServiceDurationPolicy;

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
        boolean publicVisible,
        Instant createdAt,
        Instant updatedAt
) {

    public SpaService(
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
        this(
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
                false,
                createdAt,
                updatedAt
        );
    }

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

        if (!ServiceDurationPolicy.isValidDuration(
                durationMinutes
        )) {
            throw new ServiceDomainException(
                    ServiceDurationPolicy.durationValidationMessage()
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
        if (!ServiceDurationPolicy.isValidBuffer(minutes)) {

            throw new ServiceDomainException(
                    ServiceDurationPolicy.bufferValidationMessage(
                            field
                    )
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
                false,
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
                publicVisible,
                createdAt,
                Instant.now()
        );
    }

    public SpaService changeStatus(
            ServiceStatus newStatus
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
                newStatus,
                publicVisible,
                createdAt,
                Instant.now()
        );
    }

    public SpaService changeVisibility(
            boolean newPublicVisible
    ) {
        if (publicVisible == newPublicVisible) {
            return this;
        }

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
                newPublicVisible,
                createdAt,
                Instant.now()
        );
    }

    public boolean isPubliclyAvailable() {
        return status == ServiceStatus.ACTIVE
                && publicVisible;
    }

    public int totalOccupiedMinutes() {

        return ServiceDurationPolicy.totalOccupiedMinutes(
                durationMinutes,
                bufferBeforeMinutes,
                bufferAfterMinutes
        );
    }
}
