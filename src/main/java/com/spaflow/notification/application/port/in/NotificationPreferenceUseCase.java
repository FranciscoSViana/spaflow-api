package com.spaflow.notification.application.port.in;

import com.spaflow.notification.domain.model.NotificationChannel;
import com.spaflow.notification.domain.model.NotificationEventType;
import com.spaflow.notification.domain.model.NotificationPreference;

import java.util.List;
import java.util.UUID;

public interface NotificationPreferenceUseCase {

    NotificationPreference save(
            SavePreferenceCommand command
    );

    NotificationPreference get(
            UUID tenantId,
            UUID preferenceId
    );

    List<NotificationPreference> findAll(
            UUID tenantId
    );

    record SavePreferenceCommand(

            UUID tenantId,

            NotificationEventType eventType,

            NotificationChannel channel,

            boolean enabled,

            Integer reminderOffsetMinutes,

            Long expectedVersion

    ) {
    }
}
