package com.spaflow.professional.adapter.in.web.dto;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.util.UUID;

public record ProfessionalServiceRequest(
        @NotNull
        UUID serviceId,

        @DecimalMin("0.00")
        @Digits(integer = 10, fraction = 2)
        BigDecimal customPrice,

        @Min(5)
        @Max(1440)
        Integer customDurationMinutes
) {
}
