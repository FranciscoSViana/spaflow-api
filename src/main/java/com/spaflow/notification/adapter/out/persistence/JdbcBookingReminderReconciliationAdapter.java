package com.spaflow.notification.adapter.out.persistence;

import com.spaflow.notification.application.port.out.BookingReminderReconciliationPort;
import com.spaflow.notification.domain.model.NotificationChannel;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Repository
public class JdbcBookingReminderReconciliationAdapter
        implements BookingReminderReconciliationPort {

    private static final int MAX_BATCH_SIZE = 100;

    private static final String FIND_CANDIDATES_SQL = """
            WITH configuration AS (
                SELECT
                    p.tenant_id,
                    p.channel,
                    p.reminder_offset_minutes,
                    GREATEST(
                        CAST(? AS TIMESTAMPTZ),
                        clock_timestamp()
                    ) AS current_time
                FROM notification_preferences p
                INNER JOIN tenants t
                    ON t.id = p.tenant_id
                WHERE p.tenant_id = ?
                  AND p.channel = ?
                  AND p.event_type = 'BOOKING_REMINDER'
                  AND p.enabled = TRUE
                  AND p.reminder_offset_minutes IS NOT NULL
                  AND t.status IN ('ACTIVE', 'TRIAL')
                  AND EXISTS (
                      SELECT 1
                      FROM notification_templates nt
                      WHERE nt.tenant_id = p.tenant_id
                        AND nt.event_type = p.event_type
                        AND nt.channel = p.channel
                        AND nt.active = TRUE
                  )
            ),
            eligible_bookings AS (
                SELECT
                    a.tenant_id,
                    a.id AS booking_id,
                    a.schedule_revision,
                    cfg.channel,
                    a.start_at - make_interval(
                        mins => cfg.reminder_offset_minutes
                    ) AS scheduled_at,
                    a.start_at AS expires_at
                FROM configuration cfg
                INNER JOIN appointments a
                    ON a.tenant_id = cfg.tenant_id
                INNER JOIN customers c
                    ON c.tenant_id = a.tenant_id
                   AND c.id = a.customer_id
                WHERE a.status = 'CONFIRMED'
                  AND a.start_at > cfg.current_time
                  AND a.start_at - make_interval(
                      mins => cfg.reminder_offset_minutes
                  ) > cfg.current_time
                  AND (
                      (
                          cfg.channel = 'EMAIL'
                          AND NULLIF(TRIM(c.email), '') IS NOT NULL
                      )
                      OR
                      (
                          cfg.channel = 'SMS'
                          AND NULLIF(TRIM(c.phone), '') IS NOT NULL
                      )
                  )
            )
            SELECT
                b.tenant_id,
                b.booking_id,
                b.schedule_revision,
                b.channel,
                b.scheduled_at,
                b.expires_at,
                n.id AS cancelled_notification_id
            FROM eligible_bookings b
            LEFT JOIN notification_outbox n
                ON n.tenant_id = b.tenant_id
               AND n.event_type = 'BOOKING_REMINDER'
               AND n.reference_type = 'BOOKING'
               AND n.reference_id = b.booking_id
               AND n.reference_revision = b.schedule_revision
               AND n.channel = b.channel
            WHERE (
                n.id IS NULL
                OR (
                    n.status = 'CANCELLED'
                    AND n.attempts = 0
                    AND n.claim_token IS NULL
                    AND n.locked_until IS NULL
                    AND n.sent_at IS NULL
                    AND n.finished_at IS NOT NULL
                    AND n.last_error_code IN (
                        'REMINDER_PREFERENCE_DISABLED',
                        'REMINDER_SCHEDULE_INVALID'
                    )
                    AND NOT EXISTS (
                        SELECT 1
                        FROM notification_attempts na
                        WHERE na.tenant_id = n.tenant_id
                          AND na.notification_id = n.id
                    )
                )
            )
            AND (
                CAST(? AS TIMESTAMPTZ) IS NULL
                OR (
                    b.scheduled_at,
                    b.booking_id
                ) > (
                    CAST(? AS TIMESTAMPTZ),
                    CAST(? AS UUID)
                )
            )
            ORDER BY
                b.scheduled_at ASC,
                b.booking_id ASC
            LIMIT ?
            """;

    private final JdbcTemplate jdbc;

    public JdbcBookingReminderReconciliationAdapter(
            JdbcTemplate jdbc
    ) {

        this.jdbc = Objects.requireNonNull(jdbc);
    }

    @Override
    public List<ReminderCandidate> findCandidates(
            UUID tenantId,
            NotificationChannel channel,
            Instant now,
            ReminderCursor cursor,
            int limit
    ) {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(channel);
        Objects.requireNonNull(now);

        if (limit < 1 || limit > MAX_BATCH_SIZE) {

            throw new IllegalArgumentException(
                    "Invalid reminder reconciliation batch size"
            );
        }

        Timestamp cursorTime = cursor == null
                ? null
                : Timestamp.from(cursor.scheduledAt());

        UUID cursorBookingId = cursor == null
                ? null
                : cursor.bookingId();

        return jdbc.query(
                FIND_CANDIDATES_SQL,
                (rs, rowNum) -> new ReminderCandidate(
                        rs.getObject(
                                "tenant_id",
                                UUID.class
                        ),
                        rs.getObject(
                                "booking_id",
                                UUID.class
                        ),
                        rs.getLong("schedule_revision"),
                        NotificationChannel.valueOf(
                                rs.getString("channel")
                        ),
                        rs.getObject(
                                "scheduled_at",
                                OffsetDateTime.class
                        ).toInstant(),
                        rs.getObject(
                                "expires_at",
                                OffsetDateTime.class
                        ).toInstant(),
                        rs.getObject(
                                "cancelled_notification_id",
                                UUID.class
                        )
                ),
                Timestamp.from(now),
                tenantId,
                channel.name(),
                cursorTime,
                cursorTime,
                cursorBookingId,
                limit
        );
    }
}
