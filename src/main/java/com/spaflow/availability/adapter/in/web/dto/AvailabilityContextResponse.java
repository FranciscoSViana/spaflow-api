package com.spaflow.availability.adapter.in.web.dto;

import java.time.ZoneId;
import java.util.Objects;
import java.util.UUID;

public record AvailabilityContextResponse(

        UUID tenantId,

        String timezone

) {

    public AvailabilityContextResponse {

        Objects.requireNonNull(
                tenantId,
                "Tenant ID is required"
        );

        Objects.requireNonNull(
                timezone,
                "Timezone is required"
        );

        if (timezone.isBlank()) {
            throw new IllegalArgumentException(
                    "Timezone cannot be blank"
            );
        }

        ZoneId.of(timezone);
    }
}
