package com.spaflow.notification.application.port.out;

import com.spaflow.notification.domain.model.EncryptedNotificationPayload;
import com.spaflow.notification.domain.model.NotificationMessage;

import java.util.UUID;

public interface NotificationPayloadCryptoPort {

    EncryptedNotificationPayload encrypt(
            UUID tenantId,
            UUID notificationId,
            NotificationMessage message
    );

    NotificationMessage decrypt(
            UUID tenantId,
            UUID notificationId,
            EncryptedNotificationPayload payload
    );
}
