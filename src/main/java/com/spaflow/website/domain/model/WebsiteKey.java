package com.spaflow.website.domain.model;

import java.util.UUID;

public record WebsiteKey(UUID tenantId) {

    public static WebsiteKey platform() {
        return new WebsiteKey(null);
    }

    public static WebsiteKey tenant(UUID tenantId) {

        if (tenantId == null) {
            throw new IllegalArgumentException(
                    "Estabelecimento obrigatório."
            );
        }

        return new WebsiteKey(tenantId);
    }

    public static WebsiteKey parse(String value) {

        if ("platform".equals(value)) {
            return platform();
        }

        if (value == null
                || !value.matches(
                "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"
        )) {

            throw new IllegalArgumentException(
                    "Identificação da página inválida."
            );
        }

        return tenant(UUID.fromString(value));
    }

    public boolean isPlatform() {
        return tenantId == null;
    }

    public String value() {

        return isPlatform()
                ? "platform"
                : tenantId.toString();
    }
}
