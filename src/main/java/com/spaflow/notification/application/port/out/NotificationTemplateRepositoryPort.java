package com.spaflow.notification.application.port.out;

import com.spaflow.notification.domain.model
        .NotificationChannel;
import com.spaflow.notification.domain.model
        .NotificationEventType;
import com.spaflow.notification.domain.model
        .NotificationTemplate;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface NotificationTemplateRepositoryPort {

    void insert(
            NotificationTemplate template
    );

    Optional<NotificationTemplate> findById(
            UUID tenantId,
            UUID templateId
    );

    Optional<NotificationTemplate> findActive(
            UUID tenantId,
            NotificationEventType eventType,
            NotificationChannel channel
    );

    Optional<NotificationTemplate> findLatest(
            UUID tenantId,
            NotificationEventType eventType,
            NotificationChannel channel
    );

    List<NotificationTemplate> findVersions(
            UUID tenantId,
            NotificationEventType eventType,
            NotificationChannel channel,
            int limit,
            long offset
    );

    boolean updateActiveStatus(
            NotificationTemplate template
    );
}
