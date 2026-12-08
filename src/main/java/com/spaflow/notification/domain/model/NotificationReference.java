package com.spaflow.notification.domain.model;

import java.util.Objects;
import java.util.UUID;

public record NotificationReference(

        NotificationReferenceType type,
        UUID id,
        Long revision

) {

    public NotificationReference {

        Objects.requireNonNull(
                type,
                "Reference type is required"
        );

        Objects.requireNonNull(
                id,
                "Reference id is required"
        );

        if (type == NotificationReferenceType.BOOKING) {

            NotificationValidation.require(
                    revision != null && revision >= 0,
                    "Booking revision is required"
            );

        } else {

            NotificationValidation.require(
                    revision == null,
                    "Revision is not allowed for this reference"
            );
        }
    }

    public static NotificationReference booking(
            UUID bookingId,
            long scheduleRevision
    ) {

        return new NotificationReference(
                NotificationReferenceType.BOOKING,
                bookingId,
                scheduleRevision
        );
    }

    public static NotificationReference payment(
            UUID paymentId
    ) {

        return new NotificationReference(
                NotificationReferenceType.PAYMENT,
                paymentId,
                null
        );
    }

    public static NotificationReference refund(
            UUID refundId
    ) {

        return new NotificationReference(
                NotificationReferenceType.REFUND,
                refundId,
                null
        );
    }

    public void validateFor(
            NotificationEventType eventType
    ) {

        Objects.requireNonNull(eventType);

        NotificationValidation.require(
                eventType.referenceType() == type,
                "Reference does not match notification event"
        );
    }
}
