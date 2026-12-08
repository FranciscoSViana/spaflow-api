package com.spaflow.notification.application.port.out;

import com.spaflow.notification.domain.model.NotificationChannel;

import java.time.Instant;
import java.util.UUID;

public interface BookingReminderMaintenancePort {

    int cancelObsolete(
            UUID tenantId,
            UUID bookingId,
            Instant now
    );

    int cancelByChannel(
            UUID tenantId,
            NotificationChannel channel,
            Instant now
    );

    int reschedulePending(
            UUID tenantId,
            NotificationChannel channel,
            int reminderOffsetMinutes,
            Instant now
    );

    int cancelInvalidPending(
            UUID tenantId,
            NotificationChannel channel,
            int reminderOffsetMinutes,
            Instant now
    );
}
