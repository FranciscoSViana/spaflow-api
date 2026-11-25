package com.spaflow.professional.adapter.in.web.dto;

import com.spaflow.professional.domain.model.ProfessionalStatus;
import jakarta.validation.constraints.NotNull;

public record ProfessionalStatusRequest(
        @NotNull ProfessionalStatus status
) {
}
