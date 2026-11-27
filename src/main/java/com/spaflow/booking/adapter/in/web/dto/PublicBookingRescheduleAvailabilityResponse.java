package com.spaflow.booking.adapter.in.web.dto;

import com.spaflow.booking.application.usecase
        .FindPublicBookingRescheduleAvailabilityUseCase;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record PublicBookingRescheduleAvailabilityResponse(
        UUID bookingId,
        long scheduleRevision,
        Instant currentStart,
        Instant currentEnd,
        String timezone,
        int durationMinutes,
        LocalDate from,
        LocalDate to,
        List<Day> days
) {

    public static PublicBookingRescheduleAvailabilityResponse from(
            FindPublicBookingRescheduleAvailabilityUseCase.Result result
    ) {

        return new PublicBookingRescheduleAvailabilityResponse(
                result.bookingId(),
                result.scheduleRevision(),
                result.currentStart(),
                result.currentEnd(),
                result.timezone(),
                result.durationMinutes(),
                result.from(),
                result.to(),
                result.days().stream()
                        .map(day -> new Day(
                                day.date(),
                                day.slots().stream()
                                        .map(slot -> new Slot(
                                                slot.start(),
                                                slot.end()
                                        ))
                                        .toList()
                        ))
                        .toList()
        );
    }

    public record Day(
            LocalDate date,
            List<Slot> slots
    ) {
    }

    public record Slot(
            Instant start,
            Instant end
    ) {
    }
}
