package com.spaflow.tenant.domain.model;

import com.spaflow.tenant.domain.exception.TenantDomainException;

import java.util.UUID;

public record TenantSettings(
        UUID tenantId,
        String publicName,
        String logoUrl,
        String primaryColor,
        String secondaryColor,
        String whatsappPhone,
        String contactEmail,
        PaymentPolicy paymentPolicy,
        int pendingTtlMinutes
) {
    public TenantSettings {
        if (tenantId == null) {
            throw new TenantDomainException("Tenant obrigatório.");
        }

        if (publicName == null || publicName.isBlank()
                || publicName.length() > 150) {
            throw new TenantDomainException(
                    "Nome público inválido."
            );
        }

        publicName = publicName.trim();

        if (paymentPolicy == null) {
            throw new TenantDomainException(
                    "Política de pagamento obrigatória."
            );
        }

        if (pendingTtlMinutes < 5 || pendingTtlMinutes > 1440) {
            throw new TenantDomainException(
                    "Prazo deve estar entre 5 e 1440 minutos."
            );
        }

        validateColor(primaryColor);
        validateColor(secondaryColor);

        if (logoUrl != null && logoUrl.length() > 2048) {
            throw new TenantDomainException("URL do logo muito longa.");
        }

        if (contactEmail != null && contactEmail.length() > 254) {
            throw new TenantDomainException("E-mail muito longo.");
        }

        if (whatsappPhone != null && whatsappPhone.length() > 20) {
            throw new TenantDomainException("Telefone muito longo.");
        }
    }

    public static TenantSettings defaults(
            UUID tenantId,
            String publicName
    ) {
        return new TenantSettings(
                tenantId,
                publicName,
                null,
                null,
                null,
                null,
                null,
                PaymentPolicy.NONE,
                30
        );
    }

    private static void validateColor(String color) {
        if (color != null && !color.matches("^#[0-9a-fA-F]{6}$")) {
            throw new TenantDomainException(
                    "Cor deve seguir o formato #RRGGBB."
            );
        }
    }
}
