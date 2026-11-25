package com.spaflow.availability.domain.model;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.UUID;

public record WeeklyHours(
        UUID id,
        UUID tenantId,
        UUID professionalId,
        DayOfWeek dayOfWeek,
        LocalTime start,
        LocalTime end
) {

    public WeeklyHours {
        if (id == null || tenantId == null
                || dayOfWeek == null
                || start == null || end == null) {
            throw new IllegalArgumentException(
                    "Os campos obrigatórios do expediente não foram informados."
            );
        }

        if (!start.isBefore(end)) {
            throw new IllegalArgumentException(
                    "O início do expediente deve ser anterior ao término."
            );
        }
    }
}
