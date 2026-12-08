package com.spaflow.notification.application.port.out;

import com.spaflow.notification.domain.model
        .NotificationChannel;
import com.spaflow.notification.domain.model
        .NotificationEventType;
import com.spaflow.notification.domain.model
        .NotificationPreference;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface NotificationPreferenceRepositoryPort {

    void insert(
            NotificationPreference preference
    );

    Optional<NotificationPreference> findById(
            UUID tenantId,
            UUID preferenceId
    );

    Optional<NotificationPreference> findByEventAndChannel(
            UUID tenantId,
            NotificationEventType eventType,
            NotificationChannel channel
    );

    List<NotificationPreference> findAll(
            UUID tenantId
    );

    boolean update(
            NotificationPreference preference,
            long expectedVersion
    );
}
