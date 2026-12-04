package com.spaflow.professional.adapter.in.web.dto;

import com.spaflow.shared.adapter.in.web.jackson.StrictBooleanDeserializer;
import jakarta.validation.constraints.NotNull;
import tools.jackson.databind.annotation.JsonDeserialize;

public record ProfessionalVisibilityRequest(

        @NotNull(
                message = "A visibilidade pública é obrigatória."
        )
        @JsonDeserialize(
                using = StrictBooleanDeserializer.class
        )
        Boolean publicVisible

) {
}
