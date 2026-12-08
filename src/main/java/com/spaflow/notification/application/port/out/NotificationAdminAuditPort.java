package com.spaflow.notification.application.port.out;

import com.spaflow.notification.domain.model.NotificationAdminAction;
import com.spaflow.notification.domain.model.NotificationChannel;
import com.spaflow.notification.domain.model.NotificationEventType;

import java.util.Objects;
import java.util.UUID;

public interface NotificationAdminAuditPort {

    void record(AuditEntry entry);

    record AuditEntry(

            UUID tenantId,

            UUID actorId,

            UUID resourceId,

            NotificationAdminAction action,

            NotificationEventType eventType,

            NotificationChannel channel,

            long resourceVersion,

            boolean enabled

    ) {

        public AuditEntry {

            Objects.requireNonNull(tenantId);
            Objects.requireNonNull(actorId);
            Objects.requireNonNull(resourceId);
            Objects.requireNonNull(action);
            Objects.requireNonNull(eventType);
            Objects.requireNonNull(channel);

            if (resourceVersion < 0) {

                throw new IllegalArgumentException(
                        "Invalid resource version"
                );
            }
        }
    }
}
