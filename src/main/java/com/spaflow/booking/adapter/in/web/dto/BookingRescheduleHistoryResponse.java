package com.spaflow.booking.adapter.in.web.dto;

import com.spaflow.booking.domain.model.BookingActorType;
import com.spaflow.booking.domain.model.BookingRescheduleHistory;
import com.spaflow.shared.application.port.out.RecordIdentityQueryPort.Identity;

import java.time.Instant;
import java.util.UUID;

/** Preserves the existing contract and adds the authorized display references. */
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
        UUID actorCustomerId,
        String bookingRecordNumber,
        Identity actorIdentity
) {

    public static BookingRescheduleHistoryResponse from(
            BookingRescheduleHistory history,
            String bookingRecordNumber,
            Identity actorIdentity
    ) {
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
                history.actorCustomerId(),
                bookingRecordNumber,
                actorIdentity
        );
    }

    public static BookingRescheduleHistoryResponse from(BookingRescheduleHistory history) {
        return from(history, null, null);
    }
}
