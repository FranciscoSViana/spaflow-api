package com.spaflow.notification.application.port.out;

import com.spaflow.notification.domain.model.*;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface NotificationOutboxRepositoryPort {

    boolean insertIfAbsent(
            NotificationOutbox notification
    );

    Optional<NotificationOutbox> findById(
            UUID tenantId,
            UUID notificationId
    );

    Optional<NotificationOutbox> findByIdempotencyKey(
            UUID tenantId,
            NotificationEventType eventType,
            NotificationChannel channel,
            String idempotencyKey
    );

    List<NotificationOutbox> findByReference(
            UUID tenantId,
            NotificationReferenceType referenceType,
            UUID referenceId,
            int limit,
            long offset
    );

    List<NotificationOutbox> findAll(
            UUID tenantId,
            NotificationEventType eventType,
            NotificationChannel channel,
            NotificationStatus status,
            int limit,
            long offset
    );
}
