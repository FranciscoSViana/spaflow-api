package com.spaflow.notification.adapter.out.persistence;

import com.spaflow.notification.application.port.out.NotificationReminderReactivationPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.util.Objects;
import java.util.UUID;

@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class JdbcNotificationReminderReactivationAdapter
        implements NotificationReminderReactivationPort {

    private static final String REACTIVATE_SQL = """
            WITH parameters AS MATERIALIZED (
                SELECT
                    CAST(? AS UUID) AS tenant_id,
                    CAST(? AS UUID) AS notification_id,
                    CAST(? AS UUID) AS booking_id,
                    CAST(? AS BIGINT) AS schedule_revision,
                    CAST(? AS VARCHAR) AS channel,
                    CAST(? AS UUID) AS template_id,
                    CAST(? AS TEXT) AS encrypted_payload,
                    CAST(? AS VARCHAR) AS encryption_key_version,
                    CAST(? AS TIMESTAMPTZ) AS scheduled_at,
                    CAST(? AS TIMESTAMPTZ) AS expires_at,
                    CAST(? AS UUID) AS history_id,
                    clock_timestamp() AS operation_time
            ),
            eligible AS MATERIALIZED (
                SELECT
                    n.id,
                    n.tenant_id,
                    n.status AS previous_status,
                    n.last_error_code AS previous_error_code,
                    n.scheduled_at AS previous_scheduled_at,
                    n.finished_at AS previous_finished_at
                FROM notification_outbox n
                CROSS JOIN parameters p
                INNER JOIN appointments a
                    ON a.tenant_id = p.tenant_id
                   AND a.id = p.booking_id
                INNER JOIN tenants t
                    ON t.id = p.tenant_id
                INNER JOIN notification_preferences np
                    ON np.tenant_id = p.tenant_id
                   AND np.event_type = 'BOOKING_REMINDER'
                   AND np.channel = p.channel
                INNER JOIN notification_templates nt
                    ON nt.tenant_id = p.tenant_id
                   AND nt.id = p.template_id
                   AND nt.event_type = 'BOOKING_REMINDER'
                   AND nt.channel = p.channel
                WHERE n.tenant_id = p.tenant_id
                  AND n.id = p.notification_id
                  AND n.event_type = 'BOOKING_REMINDER'
                  AND n.reference_type = 'BOOKING'
                  AND n.reference_id = p.booking_id
                  AND n.reference_revision = p.schedule_revision
                  AND n.channel = p.channel
                  AND n.status = 'CANCELLED'
                  AND n.attempts = 0
                  AND n.claim_token IS NULL
                  AND n.locked_until IS NULL
                  AND n.sent_at IS NULL
                  AND n.finished_at IS NOT NULL
                  AND n.finished_at <= p.operation_time
                  AND n.updated_at <= p.operation_time
                  AND n.last_error_code IN (
                      'REMINDER_PREFERENCE_DISABLED',
                      'REMINDER_SCHEDULE_INVALID'
                  )
                  AND t.status IN ('ACTIVE', 'TRIAL')
                  AND a.status = 'CONFIRMED'
                  AND a.schedule_revision = p.schedule_revision
                  AND a.start_at = p.expires_at
                  AND np.enabled = TRUE
                  AND np.reminder_offset_minutes IS NOT NULL
                  AND nt.active = TRUE
                  AND p.scheduled_at = a.start_at - make_interval(
                      mins => np.reminder_offset_minutes
                  )
                  AND p.scheduled_at > p.operation_time
                  AND p.scheduled_at >= n.created_at
                  AND p.expires_at > p.scheduled_at
                  AND NOT EXISTS (
                      SELECT 1
                      FROM notification_attempts na
                      WHERE na.tenant_id = n.tenant_id
                        AND na.notification_id = n.id
                  )
                FOR UPDATE OF n
            ),
            reactivated AS (
                UPDATE notification_outbox n
                   SET status = 'PENDING',
                       template_id = p.template_id,
                       encrypted_payload = p.encrypted_payload,
                       encryption_key_version =
                           p.encryption_key_version,
                       scheduled_at = p.scheduled_at,
                       next_attempt_at = p.scheduled_at,
                       expires_at = p.expires_at,
                       claim_token = NULL,
                       locked_until = NULL,
                       sent_at = NULL,
                       finished_at = NULL,
                       last_error_code = NULL,
                       updated_at = p.operation_time
                  FROM eligible e
                 CROSS JOIN parameters p
                 WHERE n.tenant_id = e.tenant_id
                   AND n.id = e.id
                   AND n.status = 'CANCELLED'
                   AND n.attempts = 0
                RETURNING n.tenant_id, n.id
            )
            INSERT INTO notification_reconciliation_history (
                id,
                tenant_id,
                notification_id,
                previous_status,
                previous_error_code,
                previous_scheduled_at,
                previous_finished_at,
                new_scheduled_at,
                occurred_at
            )
            SELECT
                p.history_id,
                r.tenant_id,
                r.id,
                e.previous_status,
                e.previous_error_code,
                e.previous_scheduled_at,
                e.previous_finished_at,
                p.scheduled_at,
                p.operation_time
            FROM reactivated r
            INNER JOIN eligible e
                ON e.tenant_id = r.tenant_id
               AND e.id = r.id
            CROSS JOIN parameters p
            """;

    private final JdbcTemplate jdbc;

    public JdbcNotificationReminderReactivationAdapter(
            JdbcTemplate jdbc
    ) {

        this.jdbc = Objects.requireNonNull(jdbc);
    }

    @Override
    public boolean reactivate(
            ReactivationCommand command
    ) {

        Objects.requireNonNull(command);

        int affected = jdbc.update(
                REACTIVATE_SQL,
                command.tenantId(),
                command.notificationId(),
                command.bookingId(),
                command.scheduleRevision(),
                command.channel().name(),
                command.templateId(),
                command.payload().ciphertext(),
                command.payload().keyVersion(),
                Timestamp.from(command.scheduledAt()),
                Timestamp.from(command.expiresAt()),
                UUID.randomUUID()
        );

        if (affected > 1) {

            throw new IllegalStateException(
                    "Unexpected reminder reactivation count"
            );
        }

        return affected == 1;
    }
}
