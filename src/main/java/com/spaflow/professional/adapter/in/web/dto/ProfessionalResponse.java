package com.spaflow.professional.adapter.in.web.dto;

import com.spaflow.professional.domain.model.Professional;
import com.spaflow.professional.domain.model.ProfessionalStatus;

import java.time.Instant;
import java.util.UUID;

public record ProfessionalResponse(
        UUID id,
        String recordNumber,
        String fullName,
        String email,
        String phone,
        String biography,
        ProfessionalStatus status,
        boolean publicVisible,
        Instant createdAt,
        Instant updatedAt
) {

    public static ProfessionalResponse from(
            Professional professional, String recordNumber
    ) {
        return new ProfessionalResponse(
                professional.id(),
                recordNumber,
                professional.fullName(),
                professional.email(),
                professional.phone(),
                professional.biography(),
                professional.status(),
                professional.publicVisible(),
                professional.createdAt(),
                professional.updatedAt()
        );
    }
}
