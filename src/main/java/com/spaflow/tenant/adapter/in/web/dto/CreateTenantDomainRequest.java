package com.spaflow.tenant.adapter.in.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateTenantDomainRequest(
        @NotBlank
        @Size(max = 253)
        String hostname
) {
}
