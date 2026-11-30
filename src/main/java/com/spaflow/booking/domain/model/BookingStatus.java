package com.spaflow.booking.domain.model;

public enum BookingStatus {

    PENDING_CONFIRMATION,
    CONFIRMED,
    CANCELLED,
    COMPLETED,
    NO_SHOW,
    EXPIRED;

    public boolean isActiveBooking() {
        return this == PENDING_CONFIRMATION
                || this == CONFIRMED;
    }

    public boolean hasProtectedOccupiedInterval() {
        return isActiveBooking()
                || this == COMPLETED;
    }

    public boolean canConfirm() {
        return this == PENDING_CONFIRMATION;
    }

    public boolean canCancel() {
        return isActiveBooking();
    }

    public boolean canComplete() {
        return this == CONFIRMED;
    }

    public boolean canMarkNoShow() {
        return this == CONFIRMED;
    }

    public boolean canExpire() {
        return this == PENDING_CONFIRMATION;
    }
}
