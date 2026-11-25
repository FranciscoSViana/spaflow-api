package com.spaflow.professional.adapter.in.web.dto;

import jakarta.validation.constraints.*;

public record ProfessionalRequest(
        @NotBlank
        @Size(max = 150)
        String fullName,

        @Email
        @Size(max = 254)
        String email,

        @Size(max = 30)
        String phone,

        String biography
) {
}
