package com.spaflow.notification.application.port.out;

import com.spaflow.notification.domain.model
        .NotificationAttempt;

import java.util.List;
import java.util.UUID;

public interface NotificationAttemptRepositoryPort {

    List<NotificationAttempt> findByNotificationId(
            UUID tenantId,
            UUID notificationId,
            int limit,
            long offset
    );
}
