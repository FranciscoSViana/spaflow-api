package com.spaflow.notification.application.port.out;

import com.spaflow.notification.domain.model.EncryptedNotificationPayload;
import com.spaflow.notification.domain.model.NotificationChannel;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public interface NotificationReminderReactivationPort {

    boolean reactivate(ReactivationCommand command);

    record ReactivationCommand(
            UUID tenantId,
            UUID notificationId,
            UUID bookingId,
            long scheduleRevision,
            NotificationChannel channel,
            UUID templateId,
            EncryptedNotificationPayload payload,
            Instant scheduledAt,
            Instant expiresAt
    ) {

        public ReactivationCommand {

            Objects.requireNonNull(tenantId);
            Objects.requireNonNull(notificationId);
            Objects.requireNonNull(bookingId);
            Objects.requireNonNull(channel);
            Objects.requireNonNull(templateId);
            Objects.requireNonNull(payload);
            Objects.requireNonNull(scheduledAt);
            Objects.requireNonNull(expiresAt);

            if (scheduleRevision < 0) {
                throw new IllegalArgumentException(
                        "Invalid booking schedule revision"
                );
            }

            if (!expiresAt.isAfter(scheduledAt)) {
                throw new IllegalArgumentException(
                        "Invalid reminder expiration"
                );
            }
        }

        @Override
        public String toString() {

            return "ReactivationCommand[" +
                    "tenantId=" + tenantId +
                    ", notificationId=" + notificationId +
                    ", bookingId=" + bookingId +
                    ", scheduleRevision=" + scheduleRevision +
                    ", channel=" + channel +
                    ", templateId=" + templateId +
                    ", scheduledAt=" + scheduledAt +
                    ", expiresAt=" + expiresAt +
                    ", payload=REDACTED]";
        }
    }
}
