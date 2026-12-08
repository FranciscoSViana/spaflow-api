package com.spaflow.notification.domain.model;

public enum NotificationChannel {

    EMAIL,
    SMS;

    public boolean requiresSubject() {

        return this == EMAIL;
    }
}
