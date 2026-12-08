package com.spaflow.notification.application.port.in;

import com.spaflow.notification.domain.model.NotificationChannel;
import com.spaflow.notification.domain.model.NotificationEventType;
import com.spaflow.notification.domain.model.NotificationReference;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

public interface NotificationEnqueueUseCase {

    EnqueueResult enqueue(
            EnqueueCommand command
    );

    enum Outcome {

        ENQUEUED,

        ALREADY_ENQUEUED,

        DISABLED,

        TEMPLATE_NOT_CONFIGURED,

        DESTINATION_UNAVAILABLE,

        EXPIRED
    }

    record EnqueueResult(

            Outcome outcome,

            UUID notificationId

    ) {

        public EnqueueResult {

            Objects.requireNonNull(outcome);

            boolean persisted =
                    outcome == Outcome.ENQUEUED
                            || outcome == Outcome.ALREADY_ENQUEUED;

            if (persisted != (notificationId != null)) {

                throw new IllegalArgumentException(
                        "Invalid notification enqueue result"
                );
            }
        }
    }

    record EnqueueCommand(

            UUID tenantId,

            NotificationEventType eventType,

            NotificationChannel channel,

            NotificationReference reference,

            String destination,

            Map<String, String> variables,

            Instant scheduledAt,

            Instant expiresAt

    ) {

        public EnqueueCommand {

            Objects.requireNonNull(tenantId);
            Objects.requireNonNull(eventType);
            Objects.requireNonNull(channel);
            Objects.requireNonNull(reference);
            Objects.requireNonNull(expiresAt);

            reference.validateFor(eventType);

            variables = variables == null
                    ? Map.of()
                    : Map.copyOf(variables);
        }

        @Override
        public String toString() {

            return "EnqueueCommand["
                    + "tenantId=" + tenantId
                    + ", eventType=" + eventType
                    + ", channel=" + channel
                    + ", reference=" + reference
                    + ", scheduledAt=" + scheduledAt
                    + ", expiresAt=" + expiresAt
                    + ", content=REDACTED"
                    + "]";
        }
    }
}
