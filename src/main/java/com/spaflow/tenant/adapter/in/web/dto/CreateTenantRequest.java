
package com.spaflow.tenant.adapter.in.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateTenantRequest(

        @NotBlank(message = "O nome é obrigatório.")
        @Size(max = 150)
        String name,

        @NotBlank(message = "O slug é obrigatório.")
        @Size(max = 100)
        String slug,

        @NotBlank(message = "O fuso horário é obrigatório.")
        @Size(max = 60)
        String timezone

) {
}
