package com.spaflow.professional.adapter.in.web.dto;

import com.spaflow.professional.domain.model.ProfessionalService;

import java.math.BigDecimal;
import java.util.UUID;

public record ProfessionalServiceResponse(
        UUID professionalId,
        UUID serviceId,
        BigDecimal customPrice,
        Integer customDurationMinutes
) {
    public static ProfessionalServiceResponse from(
            ProfessionalService association
    ) {
        return new ProfessionalServiceResponse(
                association.professionalId(),
                association.serviceId(),
                association.customPrice(),
                association.customDurationMinutes()
        );
    }
}
