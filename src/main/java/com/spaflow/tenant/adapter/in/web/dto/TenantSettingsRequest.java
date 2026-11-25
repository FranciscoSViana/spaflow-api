package com.spaflow.tenant.adapter.in.web.dto;

import com.spaflow.tenant.domain.model.PaymentPolicy;
import jakarta.validation.constraints.*;

public record TenantSettingsRequest(

        @NotBlank
        @Size(max = 150)
        String publicName,

        @Size(max = 2048)
        String logoUrl,

        @Pattern(regexp = "^#[0-9a-fA-F]{6}$")
        String primaryColor,

        @Pattern(regexp = "^#[0-9a-fA-F]{6}$")
        String secondaryColor,

        @Size(max = 20)
        String whatsappPhone,

        @Email
        @Size(max = 254)
        String contactEmail,

        @NotNull
        PaymentPolicy paymentPolicy,

        @Min(5)
        @Max(1440)
        int pendingTtlMinutes
) {
}
