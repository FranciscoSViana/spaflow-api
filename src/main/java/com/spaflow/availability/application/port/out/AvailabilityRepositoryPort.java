package com.spaflow.availability.application.port.out;

import com.spaflow.availability.domain.model.TimeBlock;
import com.spaflow.availability.domain.model.WeeklyHours;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AvailabilityRepositoryPort {

    void saveHours(WeeklyHours hours);

    void saveBlock(TimeBlock block);

    List<WeeklyHours> hours(
            UUID tenantId,
            UUID professionalId,
            DayOfWeek dayOfWeek
    );

    List<WeeklyHours> hours(
            UUID tenantId,
            UUID professionalId
    );

    Optional<WeeklyHours> findHoursById(
            UUID tenantId,
            UUID hoursId
    );

    Optional<WeeklyHours> findHoursByIdForUpdate(
            UUID tenantId,
            UUID hoursId
    );

    boolean existsOverlappingHours(
            UUID tenantId,
            UUID professionalId,
            DayOfWeek dayOfWeek,
            LocalTime start,
            LocalTime end,
            UUID excludedHoursId
    );

    boolean updateHours(WeeklyHours hours);

    boolean deleteHours(
            UUID tenantId,
            UUID hoursId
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
