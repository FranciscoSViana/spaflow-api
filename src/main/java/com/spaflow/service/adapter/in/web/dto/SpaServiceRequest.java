package com.spaflow.service.adapter.in.web.dto;

import com.spaflow.shared.domain.policy.ServiceDurationPolicy;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.util.UUID;

public record SpaServiceRequest(

        @NotNull
        UUID categoryId,

        @NotBlank
        @Size(max = 150)
        String name,

        String description,

        @NotNull
        @Min(ServiceDurationPolicy.MIN_DURATION_MINUTES)
        @Max(ServiceDurationPolicy.MAX_DURATION_MINUTES)
        Integer durationMinutes,

        @Min(ServiceDurationPolicy.MIN_BUFFER_MINUTES)
        @Max(ServiceDurationPolicy.MAX_BUFFER_MINUTES)
        Integer bufferBeforeMinutes,

        @Min(ServiceDurationPolicy.MIN_BUFFER_MINUTES)
        @Max(ServiceDurationPolicy.MAX_BUFFER_MINUTES)
        Integer bufferAfterMinutes,

        @NotNull
        @DecimalMin("0.00")
        @Digits(integer = 10, fraction = 2)
        BigDecimal price
) {
}
