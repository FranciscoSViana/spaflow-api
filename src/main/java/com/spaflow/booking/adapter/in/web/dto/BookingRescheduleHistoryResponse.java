package com.spaflow.booking.adapter.in.web.dto;

import com.spaflow.booking.domain.model.BookingActorType;
import com.spaflow.booking.domain.model.BookingRescheduleHistory;

import java.time.Instant;
import java.util.UUID;

public record BookingRescheduleHistoryResponse(
        UUID id,
        UUID bookingId,
        Instant previousStart,
        Instant previousEnd,
        Instant newStart,
        Instant newEnd,
        UUID changedBy,
        String reason,
        Instant changedAt,
        BookingActorType actorType,
        UUID actorCustomerId
) {

    public static BookingRescheduleHistoryResponse from(BookingRescheduleHistory history) {

        return new BookingRescheduleHistoryResponse(
                history.id(),
                history.bookingId(),
                history.previousStartAt(),
                history.previousEndAt(),
                history.newStartAt(),
                history.newEndAt(),
                history.changedBy(),
                history.reason(),
                history.changedAt(),
                history.actorType(),
                history.actorCustomerId()
        );
    }
}
