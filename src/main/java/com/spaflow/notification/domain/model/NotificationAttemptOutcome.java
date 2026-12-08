package com.spaflow.notification.domain.model;

public enum NotificationAttemptOutcome {

    SENT,
    RETRYABLE_FAILURE,
    PERMANENT_FAILURE,
    LEASE_EXPIRED,
    CANCELLED;

    public boolean isSuccessful() {

        return this == SENT;
    }
}
