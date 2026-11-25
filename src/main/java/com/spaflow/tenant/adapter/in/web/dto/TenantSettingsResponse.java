package com.spaflow.tenant.adapter.in.web.dto;

import com.spaflow.tenant.domain.model.PaymentPolicy;
import com.spaflow.tenant.domain.model.TenantSettings;

import java.util.UUID;

public record TenantSettingsResponse(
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
    public static TenantSettingsResponse from(
            TenantSettings settings
    ) {
        return new TenantSettingsResponse(
                settings.tenantId(),
                settings.publicName(),
                settings.logoUrl(),
                settings.primaryColor(),
                settings.secondaryColor(),
                settings.whatsappPhone(),
                settings.contactEmail(),
                settings.paymentPolicy(),
                settings.pendingTtlMinutes()
        );
    }
}
