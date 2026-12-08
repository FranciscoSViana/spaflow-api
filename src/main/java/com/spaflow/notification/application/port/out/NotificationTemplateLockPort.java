package com.spaflow.notification.application.port.out;

import com.spaflow.notification.domain.model.NotificationChannel;
import com.spaflow.notification.domain.model.NotificationEventType;

import java.util.UUID;

public interface NotificationTemplateLockPort {

    void lock(
            UUID tenantId,
            NotificationEventType eventType,
            NotificationChannel channel
    );
}