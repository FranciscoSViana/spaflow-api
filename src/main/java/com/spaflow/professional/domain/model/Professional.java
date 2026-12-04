package com.spaflow.professional.domain.model;

import com.spaflow.professional.domain.exception.ProfessionalDomainException;

import java.time.Instant;
import java.util.UUID;

public record Professional(
        UUID id,
        UUID tenantId,
        String fullName,
        String email,
        String phone,
        String biography,
        ProfessionalStatus status,
        boolean publicVisible,
        Instant createdAt,
        Instant updatedAt
) {

    public Professional(
            UUID id,
            UUID tenantId,
            String fullName,
            String email,
            String phone,
            String biography,
            ProfessionalStatus status,
            Instant createdAt,
            Instant updatedAt
    ) {
        this(
                id,
                tenantId,
                fullName,
                email,
                phone,
                biography,
                status,
                false,
                createdAt,
                updatedAt
        );
    }

    public Professional {
        if (id == null || tenantId == null
                || status == null || createdAt == null
                || updatedAt == null) {
            throw new ProfessionalDomainException(
                    "Dados obrigatórios do profissional ausentes."
            );
        }

        if (fullName == null || fullName.isBlank()) {
            throw new ProfessionalDomainException(
                    "O nome do profissional é obrigatório."
            );
        }

        fullName = fullName.trim().replaceAll("\\s+", " ");

        if (fullName.length() > 150) {
            throw new ProfessionalDomainException(
                    "O nome deve ter até 150 caracteres."
            );
        }

        email = normalize(email);
        phone = normalize(phone);
        biography = normalize(biography);

        if (email != null && email.length() > 254) {
            throw new ProfessionalDomainException(
                    "E-mail muito longo."
            );
        }

        if (phone != null && phone.length() > 30) {
            throw new ProfessionalDomainException(
                    "Telefone muito longo."
            );
        }
    }

    public static Professional create(
            UUID tenantId,
            String fullName,
            String email,
            String phone,
            String biography
    ) {
        Instant now = Instant.now();

        return new Professional(
                UUID.randomUUID(),
                tenantId,
                fullName,
                email,
                phone,
                biography,
                ProfessionalStatus.ACTIVE,
                false,
                now,
                now
        );
    }

    public Professional update(
            String fullName,
            String email,
            String phone,
            String biography
    ) {
        return new Professional(
                id,
                tenantId,
                fullName,
                email,
                phone,
                biography,
                status,
                publicVisible,
                createdAt,
                Instant.now()
        );
    }

    public Professional changeStatus(
            ProfessionalStatus newStatus
    ) {
        return new Professional(
                id,
                tenantId,
                fullName,
                email,
                phone,
                biography,
                newStatus,
                publicVisible,
                createdAt,
                Instant.now()
        );
    }

    public Professional changeVisibility(
            boolean newPublicVisible
    ) {
        if (publicVisible == newPublicVisible) {
            return this;
        }

        return new Professional(
                id,
                tenantId,
                fullName,
                email,
                phone,
                biography,
                status,
                newPublicVisible,
                createdAt,
                Instant.now()
        );
    }

    public boolean isPubliclyAvailable() {
        return status == ProfessionalStatus.ACTIVE
                && publicVisible;
    }

    public boolean canReceiveAppointments() {
        return status == ProfessionalStatus.ACTIVE;
    }

    private static String normalize(String value) {
        return value == null || value.isBlank()
                ? null
                : value.trim();
    }
}
