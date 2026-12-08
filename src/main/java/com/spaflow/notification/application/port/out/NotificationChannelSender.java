package com.spaflow.notification.application.port.out;

import com.spaflow.notification.domain.model.NotificationChannel;
import com.spaflow.notification.domain.model.NotificationMessage;

import java.util.UUID;

public interface NotificationChannelSender {

    NotificationChannel channel();

    void send(
            UUID tenantId,
            UUID notificationId,
            NotificationMessage message
    );
}
