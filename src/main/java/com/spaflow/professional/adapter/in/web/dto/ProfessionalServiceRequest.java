package com.spaflow.professional.adapter.in.web.dto;

import com.spaflow.shared.domain.policy.ServiceDurationPolicy;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.util.UUID;

public record ProfessionalServiceRequest(

        @NotNull
        UUID serviceId,

        @DecimalMin("0.00")
        @Digits(integer = 10, fraction = 2)
        BigDecimal customPrice,

        @Min(ServiceDurationPolicy.MIN_DURATION_MINUTES)
        @Max(ServiceDurationPolicy.MAX_DURATION_MINUTES)
        Integer customDurationMinutes
) {
}
