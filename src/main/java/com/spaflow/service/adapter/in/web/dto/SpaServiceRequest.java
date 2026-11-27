package com.spaflow.service.adapter.in.web.dto;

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
        @Min(5)
        @Max(1440)
        Integer durationMinutes,

        @Min(0)
        @Max(240)
        Integer bufferBeforeMinutes,

        @Min(0)
        @Max(240)
        Integer bufferAfterMinutes,

        @NotNull
        @DecimalMin("0.00")
        @Digits(integer = 10, fraction = 2)
        BigDecimal price
) {
}
