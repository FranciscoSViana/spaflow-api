package com.spaflow.notification.application.port.out;

import com.spaflow.notification.domain.model.NotificationMessage;

import java.util.UUID;

public interface NotificationDeliveryPort {

    void send(
            UUID tenantId,
            UUID notificationId,
            NotificationMessage message
    );
}
