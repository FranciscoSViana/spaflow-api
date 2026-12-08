package com.spaflow.notification.domain.model;

public enum NotificationEventType {

    BOOKING_REQUESTED,
    BOOKING_CONFIRMED,
    BOOKING_CANCELLED,
    BOOKING_RESCHEDULED,
    BOOKING_REMINDER,

    PAYMENT_RECEIVED,
    PAYMENT_REFUNDED;

    public NotificationReferenceType referenceType() {

        return switch (this) {

            case BOOKING_REQUESTED,
                 BOOKING_CONFIRMED,
                 BOOKING_CANCELLED,
                 BOOKING_RESCHEDULED,
                 BOOKING_REMINDER -> NotificationReferenceType.BOOKING;

            case PAYMENT_RECEIVED -> NotificationReferenceType.PAYMENT;

            case PAYMENT_REFUNDED -> NotificationReferenceType.REFUND;
        };
    }

    public boolean requiresScheduleRevision() {

        return referenceType()
                == NotificationReferenceType.BOOKING;
    }

    public boolean isReminder() {

        return this == BOOKING_REMINDER;
    }
}
