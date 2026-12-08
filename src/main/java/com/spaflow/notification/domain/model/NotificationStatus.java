package com.spaflow.notification.domain.model;

public enum NotificationStatus {

    PENDING,
    PROCESSING,
    RETRY,
    SENT,
    FAILED,
    CANCELLED;

    public boolean isTerminal() {

        return switch (this) {

            case SENT, FAILED, CANCELLED -> true;

            case PENDING, PROCESSING, RETRY -> false;
        };
    }

    public boolean isDispatchable() {

        return this == PENDING || this == RETRY;
    }

    public boolean isProcessing() {

        return this == PROCESSING;
    }
}
