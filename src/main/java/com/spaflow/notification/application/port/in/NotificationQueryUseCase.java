package com.spaflow.notification.application.port.in;

import com.spaflow.notification.domain.model.*;

import java.util.List;
import java.util.UUID;

public interface NotificationQueryUseCase {

    NotificationSummary get(
            UUID tenantId,
            UUID notificationId
    );

    List<NotificationSummary> findAll(
            UUID tenantId,
            NotificationEventType eventType,
            NotificationChannel channel,
            NotificationStatus status,
            int page,
            int size
    );

    List<NotificationSummary> findByReference(
            UUID tenantId,
            NotificationReferenceType referenceType,
            UUID referenceId,
            int page,
            int size
    );

    List<NotificationAttempt> findAttempts(
            UUID tenantId,
            UUID notificationId,
            int page,
            int size
    );
}
