
package com.spaflow.tenant.domain.model;

import com.spaflow.tenant.domain.exception.TenantDomainException;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

public final class Tenant {

    private static final Pattern SLUG_PATTERN =
            Pattern.compile("^[a-z0-9]+(?:-[a-z0-9]+)*$");

    private final UUID id;
    private final String name;
    private final String slug;
    private final TenantStatus status;
    private final String timezone;
    private final Instant createdAt;
    private final Instant updatedAt;

    private Tenant(
            UUID id,
            String name,
            String slug,
            TenantStatus status,
            String timezone,
            Instant createdAt,
            Instant updatedAt
    ) {
        if (id == null || status == null
                || createdAt == null || updatedAt == null) {
            throw new TenantDomainException(
                    "Os dados obrigatórios do tenant são inválidos."
            );
        }

        this.id = id;
        this.name = validateName(name);
        this.slug = validateSlug(slug);
        this.status = status;
        this.timezone = validateTimezone(timezone);
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public static Tenant create(
            String name,
            String slug,
            String timezone
    ) {
        Instant now = Instant.now();

        return new Tenant(
                UUID.randomUUID(),
                name,
                slug,
                TenantStatus.ACTIVE,
                timezone,
                now,
                now
        );
    }

    public static Tenant restore(
            UUID id,
            String name,
            String slug,
            TenantStatus status,
            String timezone,
            Instant createdAt,
            Instant updatedAt
    ) {
        return new Tenant(
                id, name, slug, status,
                timezone, createdAt, updatedAt
        );
    }

    private static String validateName(String value) {
        if (value == null || value.isBlank()) {
            throw new TenantDomainException(
                    "O nome do spa é obrigatório."
            );
        }

        String normalized = value.trim();

        if (normalized.length() > 150) {
            throw new TenantDomainException(
                    "O nome deve ter no máximo 150 caracteres."
            );
        }

        return normalized;
    }

    private static String validateSlug(String value) {
        if (value == null || value.isBlank()) {
            throw new TenantDomainException(
                    "O slug é obrigatório."
            );
        }

        String normalized = value.trim()
                .toLowerCase(Locale.ROOT);

        if (normalized.length() > 100
                || !SLUG_PATTERN.matcher(normalized).matches()) {
            throw new TenantDomainException(
                    "O slug deve conter letras minúsculas, " +
                            "números e hífens entre palavras."
            );
        }

        return normalized;
    }

    private static String validateTimezone(String value) {
        if (value == null || value.isBlank()
                || value.length() > 60) {
            throw new TenantDomainException(
                    "O fuso horário é inválido."
            );
        }

        try {
            ZoneId.of(value);
            return value;
        } catch (DateTimeException exception) {
            throw new TenantDomainException(
                    "O fuso horário informado não existe."
            );
        }
    }

    public boolean canOperate() {
        return status.canOperate();
    }

    public UUID getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getSlug() {
        return slug;
    }

    public TenantStatus getStatus() {
        return status;
    }

    public String getTimezone() {
        return timezone;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
