package com.spaflow.availability.application.port.out;

import com.spaflow.availability.domain.model.TimeBlock;
import com.spaflow.availability.domain.model.WeeklyHours;

import java.time.DayOfWeek;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface AvailabilityRepositoryPort {

    void saveHours(WeeklyHours hours);

    void saveBlock(TimeBlock block);

    List<WeeklyHours> hours(
            UUID tenantId,
            UUID professionalId,
            DayOfWeek dayOfWeek
    );

    List<TimeBlock> blocks(
            UUID tenantId,
            UUID professionalId,
            Instant from,
            Instant to
    );

    boolean professionalBelongsToTenant(
            UUID tenantId,
            UUID professionalId
    );
}
