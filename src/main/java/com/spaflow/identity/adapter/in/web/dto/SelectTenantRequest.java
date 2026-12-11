package com.spaflow.identity.adapter.in.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.util.UUID;

public record SelectTenantRequest(

        @NotBlank
        @Pattern(regexp = "[A-Za-z0-9_-]{43}")
        String selectionToken,

        @NotNull
        UUID tenantId

) {

    @Override
    public String toString() {

        return "SelectTenantRequest["
                + "selectionToken=REDACTED"
                + ", tenantId=" + tenantId
                + "]";
    }
}
