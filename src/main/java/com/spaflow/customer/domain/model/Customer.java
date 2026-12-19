package com.spaflow.customer.domain.model;

import com.spaflow.customer.domain.exception.CustomerDomainException;

import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

public final class Customer {

    private final UUID id;
    private final UUID tenantId;
    private final Long recordNumber;
    private final String fullName;
    private final String phone;
    private final String email;
    private final String notes;
    private final Instant createdAt;
    private final Instant updatedAt;

    private Customer(
            UUID id,
            UUID tenantId,
            String fullName,
            String phone,
            String email,
            String notes,
            Instant createdAt,
            Instant updatedAt,
            Long recordNumber
    ) {
        if (id == null || tenantId == null
                || createdAt == null || updatedAt == null) {
            throw new CustomerDomainException(
                    "Identificação ou datas do cliente inválidas."
            );
        }

        if (recordNumber != null && recordNumber <= 0) {
            throw new CustomerDomainException("Número de registro inválido.");
        }

        this.recordNumber = recordNumber;
        this.id = id;
        this.tenantId = tenantId;
        this.fullName = normalizeName(fullName);
        this.phone = normalizePhone(phone);
        this.email = normalizeEmail(email);
        this.notes = normalizeNotes(notes);
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public static Customer create(
            UUID tenantId,
            String fullName,
            String phone,
            String email,
            String notes
    ) {
        Instant now = Instant.now();

        return new Customer(
                UUID.randomUUID(),
                tenantId,
                fullName,
                phone,
                email,
                notes,
                now,
                now,
                null
        );
    }

    public static Customer restore(
            UUID id,
            UUID tenantId,
            String fullName,
            String phone,
            String email,
            String notes,
            Instant createdAt,
            Instant updatedAt
    ) {
        return new Customer(
                id, tenantId, fullName, phone,
                email, notes, createdAt, updatedAt, null
        );
    }

    public static Customer restore(
            UUID id,
            UUID tenantId,
            String fullName,
            String phone,
            String email,
            String notes,
            Instant createdAt,
            Instant updatedAt,
            Long recordNumber
    ) {
        if (recordNumber == null) {
            throw new CustomerDomainException("Número de registro persistido ausente.");
        }
        return new Customer(id, tenantId, fullName, phone,
                email, notes, createdAt, updatedAt, recordNumber);
    }

    public Customer update(
            String fullName,
            String phone,
            String email,
            String notes
    ) {
        return new Customer(
                id,
                tenantId,
                fullName,
                phone,
                email,
                notes,
                createdAt,
                Instant.now(),
                recordNumber
        );
    }

    private static String normalizeName(String value) {
        if (value == null || value.isBlank()) {
            throw new CustomerDomainException(
                    "O nome do cliente é obrigatório."
            );
        }

        String normalized = value.trim()
                .replaceAll("\\s+", " ");

        if (normalized.length() > 150) {
            throw new CustomerDomainException(
                    "O nome deve ter no máximo 150 caracteres."
            );
        }

        return normalized;
    }

    private static String normalizePhone(String value) {
        if (value == null || value.isBlank()) {
            throw new CustomerDomainException(
                    "O telefone é obrigatório."
            );
        }

        String normalized = value.trim()
                .replaceAll("[\\s()\\-.]", "");

        if (!normalized.matches("\\+?[0-9]{10,15}")) {
            throw new CustomerDomainException(
                    "Telefone inválido. Informe DDD e número."
            );
        }

        return normalized;
    }

    private static String normalizeEmail(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }

        String normalized = value.trim()
                .toLowerCase(Locale.ROOT);

        if (normalized.length() > 254
                || !normalized.matches(
                "^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$"
        )) {
            throw new CustomerDomainException(
                    "E-mail inválido."
            );
        }

        return normalized;
    }

    private static String normalizeNotes(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }

        String normalized = value.trim();

        if (normalized.length() > 5000) {
            throw new CustomerDomainException(
                    "Observações devem ter no máximo 5000 caracteres."
            );
        }

        return normalized;
    }

    public UUID getId() {
        return id;
    }

    public UUID getTenantId() {
        return tenantId;
    }

    public Long getRecordNumber() {
        return recordNumber;
    }

    public String getFullName() {
        return fullName;
    }

    public String getPhone() {
        return phone;
    }

    public String getEmail() {
        return email;
    }

    public String getNotes() {
        return notes;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
