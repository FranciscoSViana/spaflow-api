package com.spaflow.booking.adapter.in.web.dto;

import com.spaflow.booking.domain.model.BookingActorType;
import com.spaflow.booking.domain.model.BookingStatus;
import com.spaflow.booking.domain.model.BookingStatusHistory;
import com.spaflow.shared.application.port.out.RecordIdentityQueryPort.Identity;

import java.time.Instant;
import java.util.UUID;

/** Preserves the original history contract and adds authorized display identities. */
public record BookingStatusHistoryResponse(
        UUID id,
        UUID tenantId,
        UUID bookingId,
        BookingStatus previousStatus,
        BookingStatus newStatus,
        UUID changedBy,
        String reason,
        Instant changedAt,
        BookingActorType actorType,
        UUID actorCustomerId,
        String bookingRecordNumber,
        Identity actorIdentity
) {
    public static BookingStatusHistoryResponse from(BookingStatusHistory history,
                                                     String bookingRecordNumber,
                                                     Identity actorIdentity) {
        return new BookingStatusHistoryResponse(history.id(), history.tenantId(),
                history.bookingId(), history.previousStatus(), history.newStatus(),
                history.changedBy(), history.reason(), history.changedAt(),
                history.actorType(), history.actorCustomerId(), bookingRecordNumber, actorIdentity);
    }
}
