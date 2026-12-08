package com.spaflow.notification.application.service;

import com.spaflow.notification.application.port.out.BookingReminderMaintenancePort;
import com.spaflow.notification.application.port.out.NotificationTemplateLockPort;
import com.spaflow.notification.domain.model.NotificationChannel;
import com.spaflow.notification.domain.model.NotificationEventType;
import com.spaflow.notification.domain.model.NotificationPreference;
import com.spaflow.shared.application.port.out.DatabaseTimePort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Service
@Transactional(propagation = Propagation.MANDATORY)
public class BookingReminderMaintenanceService {

    private final BookingReminderMaintenancePort maintenance;

    private final NotificationTemplateLockPort lock;

    private final DatabaseTimePort databaseTime;

    public BookingReminderMaintenanceService(
            BookingReminderMaintenancePort maintenance,
            NotificationTemplateLockPort lock,
            DatabaseTimePort databaseTime
    ) {

        this.maintenance =
                Objects.requireNonNull(maintenance);

        this.lock =
                Objects.requireNonNull(lock);

        this.databaseTime =
                Objects.requireNonNull(databaseTime);
    }

    public void bookingChanged(
            UUID tenantId,
            UUID bookingId
    ) {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(bookingId);

        lock.lock(
                tenantId,
                NotificationEventType.BOOKING_REMINDER,
                NotificationChannel.EMAIL
        );

        lock.lock(
                tenantId,
                NotificationEventType.BOOKING_REMINDER,
                NotificationChannel.SMS
        );

        Instant now = databaseTime.now();

        maintenance.cancelObsolete(
                tenantId,
                bookingId,
                now
        );
    }

    public void preferenceChanged(
            NotificationPreference previous,
            NotificationPreference current
    ) {

        Objects.requireNonNull(current);

        if (!current.eventType().isReminder()) {

            return;
        }

        if (previous != null) {

            validateSamePreference(
                    previous,
                    current
            );

            if (previous.equals(current)) {

                return;
            }
        }

        lock.lock(
                current.tenantId(),
                current.eventType(),
                current.channel()
        );

        Instant now = databaseTime.now();

        if (!current.enabled()) {

            maintenance.cancelByChannel(
                    current.tenantId(),
                    current.channel(),
                    now
            );

            return;
        }

        int offset =
                current.reminderOffsetMinutes();

        maintenance.cancelInvalidPending(
                current.tenantId(),
                current.channel(),
                offset,
                now
        );

        maintenance.reschedulePending(
                current.tenantId(),
                current.channel(),
                offset,
                now
        );
    }

    private void validateSamePreference(
            NotificationPreference previous,
            NotificationPreference current
    ) {

        if (!previous.id().equals(current.id())
                || !previous.tenantId().equals(current.tenantId())
                || previous.eventType() != current.eventType()
                || previous.channel() != current.channel()) {

            throw new IllegalArgumentException(
                    "Notification preference identity mismatch"
            );
        }
    }
}
