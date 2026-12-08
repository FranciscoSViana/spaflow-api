package com.spaflow.notification.application.port.out;

import com.spaflow.notification.domain.model.NotificationChannel;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public interface BookingReminderReconciliationPort {

    default List<ReminderCandidate> findCandidates(
            UUID tenantId,
            NotificationChannel channel,
            Instant now,
            int limit
    ) {

        return findCandidates(
                tenantId,
                channel,
                now,
                null,
                limit
        );
    }

    List<ReminderCandidate> findCandidates(
            UUID tenantId,
            NotificationChannel channel,
            Instant now,
            ReminderCursor cursor,
            int limit
    );

    record ReminderCursor(

            Instant scheduledAt,

            UUID bookingId

    ) {

        public ReminderCursor {

            Objects.requireNonNull(scheduledAt);
            Objects.requireNonNull(bookingId);
        }

        public static ReminderCursor from(
                ReminderCandidate candidate
        ) {

            Objects.requireNonNull(candidate);

            return new ReminderCursor(
                    candidate.scheduledAt(),
                    candidate.bookingId()
            );
        }
    }

    record ReminderCandidate(

            UUID tenantId,

            UUID bookingId,

            long scheduleRevision,

            NotificationChannel channel,

            Instant scheduledAt,

            Instant expiresAt,

            UUID cancelledNotificationId

    ) {

        public ReminderCandidate {

            Objects.requireNonNull(tenantId);
            Objects.requireNonNull(bookingId);
            Objects.requireNonNull(channel);
            Objects.requireNonNull(scheduledAt);
            Objects.requireNonNull(expiresAt);

            if (scheduleRevision < 0) {

                throw new IllegalArgumentException(
                        "Invalid booking schedule revision"
                );
            }

            if (!expiresAt.isAfter(scheduledAt)) {

                throw new IllegalArgumentException(
                        "Invalid reminder schedule"
                );
            }
        }

        public boolean requiresReactivation() {

            return cancelledNotificationId != null;
        }
    }
}
