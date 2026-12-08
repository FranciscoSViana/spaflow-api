package com.spaflow.notification.application.port.out;

import com.spaflow.notification.domain.model.NotificationChannel;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

public interface ReminderReconciliationConfigurationPort {

    List<ReminderConfiguration> findEnabledAfter(
            ReminderConfiguration cursor,
            int limit
    );

    record ReminderConfiguration(

            UUID tenantId,

            NotificationChannel channel

    ) {

        public ReminderConfiguration {

            Objects.requireNonNull(tenantId);
            Objects.requireNonNull(channel);
        }
    }
}
