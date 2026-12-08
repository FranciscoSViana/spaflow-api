package com.spaflow.notification.adapter.out.persistence;

import com.spaflow.notification.application.port.out.BookingReminderMaintenancePort;
import com.spaflow.notification.domain.model.NotificationChannel;
import com.spaflow.notification.domain.model.NotificationPreference;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class JdbcBookingReminderMaintenanceAdapter implements BookingReminderMaintenancePort {

    private static final String CANCEL_OBSOLETE_SQL = """
            UPDATE notification_outbox n
            SET
                status = 'CANCELLED',
                finished_at = ?,
                updated_at = ?,
                last_error_code = 'BOOKING_REMINDER_OBSOLETE'
            WHERE n.tenant_id = ?
                AND n.reference_id = ?
                AND n.reference_type = 'BOOKING'
                AND n.event_type = 'BOOKING_REMINDER'
                AND n.status IN ('PENDING', 'RETRY')
                AND n.updated_at <= ?
                AND NOT EXISTS (
                    SELECT 1
                    FROM appointments a
                    WHERE a.tenant_id = n.tenant_id
                        AND a.id = n.reference_id
                        AND a.schedule_revision = n.reference_revision
                        AND a.status = 'CONFIRMED'
                        AND a.start_at > ?
                )
            """;

    private static final String CANCEL_BY_CHANNEL_SQL = """
            UPDATE notification_outbox n
            SET
                status = 'CANCELLED',
                finished_at = ?,
                updated_at = ?,
                last_error_code = 'REMINDER_PREFERENCE_DISABLED'
            WHERE n.tenant_id = ?
                AND n.channel = ?
                AND n.reference_type = 'BOOKING'
                AND n.event_type = 'BOOKING_REMINDER'
                AND n.status IN ('PENDING', 'RETRY')
                AND n.updated_at <= ?
            """;

    private static final String RESCHEDULE_PENDING_SQL = """
            UPDATE notification_outbox n
            SET
                scheduled_at =
                    a.start_at - make_interval(mins => ?),
                next_attempt_at =
                    a.start_at - make_interval(mins => ?),
                updated_at = ?
            FROM appointments a
            WHERE n.tenant_id = ?
                AND n.channel = ?
                AND n.reference_type = 'BOOKING'
                AND n.event_type = 'BOOKING_REMINDER'
                AND n.status = 'PENDING'
                AND n.attempts = 0
                AND n.updated_at <= ?
                AND a.tenant_id = n.tenant_id
                AND a.id = n.reference_id
                AND a.schedule_revision = n.reference_revision
                AND a.status = 'CONFIRMED'
                AND a.start_at - make_interval(mins => ?) > ?
                AND a.start_at - make_interval(mins => ?) >= n.created_at
                AND a.start_at - make_interval(mins => ?) < n.expires_at
                AND n.scheduled_at IS DISTINCT FROM
                    a.start_at - make_interval(mins => ?)
            """;

    private static final String CANCEL_INVALID_PENDING_SQL = """
            UPDATE notification_outbox n
            SET
                status = 'CANCELLED',
                finished_at = ?,
                updated_at = ?,
                last_error_code = 'REMINDER_SCHEDULE_INVALID'
            WHERE n.tenant_id = ?
                AND n.channel = ?
                AND n.reference_type = 'BOOKING'
                AND n.event_type = 'BOOKING_REMINDER'
                AND n.status = 'PENDING'
                AND n.attempts = 0
                AND n.updated_at <= ?
                AND NOT EXISTS (
                    SELECT 1
                    FROM appointments a
                    WHERE a.tenant_id = n.tenant_id
                        AND a.id = n.reference_id
                        AND a.schedule_revision = n.reference_revision
                        AND a.status = 'CONFIRMED'
                        AND a.start_at - make_interval(mins => ?) > ?
                        AND a.start_at - make_interval(mins => ?) >= n.created_at
                        AND a.start_at - make_interval(mins => ?) < n.expires_at
                )
            """;

    private final JdbcTemplate jdbc;

    public JdbcBookingReminderMaintenanceAdapter(
            JdbcTemplate jdbc
    ) {

        this.jdbc = Objects.requireNonNull(jdbc);
    }

    @Override
    public int cancelObsolete(
            UUID tenantId,
            UUID bookingId,
            Instant now
    ) {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(bookingId);
        Objects.requireNonNull(now);

        Timestamp timestamp = Timestamp.from(now);

        return jdbc.update(
                CANCEL_OBSOLETE_SQL,
                timestamp,
                timestamp,
                tenantId,
                bookingId,
                timestamp,
                timestamp
        );
    }

    @Override
    public int cancelByChannel(
            UUID tenantId,
            NotificationChannel channel,
            Instant now
    ) {

        validateScope(tenantId, channel, now);

        Timestamp timestamp = Timestamp.from(now);

        return jdbc.update(
                CANCEL_BY_CHANNEL_SQL,
                timestamp,
                timestamp,
                tenantId,
                channel.name(),
                timestamp
        );
    }

    @Override
    public int reschedulePending(
            UUID tenantId,
            NotificationChannel channel,
            int reminderOffsetMinutes,
            Instant now
    ) {

        validateScope(tenantId, channel, now);

        validateOffset(reminderOffsetMinutes);

        Timestamp timestamp = Timestamp.from(now);

        return jdbc.update(
                RESCHEDULE_PENDING_SQL,
                reminderOffsetMinutes,
                reminderOffsetMinutes,
                timestamp,
                tenantId,
                channel.name(),
                timestamp,
                reminderOffsetMinutes,
                timestamp,
                reminderOffsetMinutes,
                reminderOffsetMinutes,
                reminderOffsetMinutes
        );
    }

    @Override
    public int cancelInvalidPending(
            UUID tenantId,
            NotificationChannel channel,
            int reminderOffsetMinutes,
            Instant now
    ) {

        validateScope(tenantId, channel, now);

        validateOffset(reminderOffsetMinutes);

        Timestamp timestamp = Timestamp.from(now);

        return jdbc.update(
                CANCEL_INVALID_PENDING_SQL,
                timestamp,
                timestamp,
                tenantId,
                channel.name(),
                timestamp,
                reminderOffsetMinutes,
                timestamp,
                reminderOffsetMinutes,
                reminderOffsetMinutes
        );
    }

    private void validateScope(
            UUID tenantId,
            NotificationChannel channel,
            Instant now
    ) {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(channel);
        Objects.requireNonNull(now);
    }

    private void validateOffset(int offset) {

        if (offset < NotificationPreference.MIN_REMINDER_MINUTES
                || offset > NotificationPreference.MAX_REMINDER_MINUTES) {

            throw new IllegalArgumentException(
                    "Invalid reminder offset"
            );
        }
    }
}
