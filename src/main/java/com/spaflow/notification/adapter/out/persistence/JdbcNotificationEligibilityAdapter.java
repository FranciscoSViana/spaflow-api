package com.spaflow.notification.adapter.out.persistence;

import com.spaflow.notification.application.port.out.NotificationEligibilityPort;
import com.spaflow.notification.domain.model.NotificationMessage;
import com.spaflow.notification.domain.model.NotificationOutbox;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Objects;

@Repository
public class JdbcNotificationEligibilityAdapter
        implements NotificationEligibilityPort {

    private static final String ELIGIBILITY_SQL = """
            WITH candidate AS (
                SELECT
                    n.tenant_id,
                    n.event_type,
                    n.channel,
                    n.reference_type,
                    n.reference_id,
                    n.reference_revision,
                    n.scheduled_at,
                    p.reminder_offset_minutes
                FROM notification_outbox n
                INNER JOIN tenants t
                    ON t.id = n.tenant_id
                INNER JOIN notification_preferences p
                    ON p.tenant_id = n.tenant_id
                    AND p.event_type = n.event_type
                    AND p.channel = n.channel
                WHERE n.tenant_id = ?
                    AND n.id = ?
                    AND n.claim_token = ?
                    AND n.status = 'PROCESSING'
                    AND n.locked_until > clock_timestamp()
                    AND n.expires_at > clock_timestamp()
                    AND n.updated_at <= ?
                    AND t.status IN ('ACTIVE', 'TRIAL')
                    AND p.enabled = TRUE
            ),
            eligible_customers AS (
                SELECT
                    c.tenant_id,
                    c.email,
                    c.phone,
                    n.channel
                FROM candidate n
                INNER JOIN appointments a
                    ON a.tenant_id = n.tenant_id
                    AND a.id = n.reference_id
                INNER JOIN customers c
                    ON c.tenant_id = a.tenant_id
                    AND c.id = a.customer_id
                WHERE n.reference_type = 'BOOKING'
                    AND a.schedule_revision = n.reference_revision
                    AND (
                        (
                            n.event_type = 'BOOKING_REQUESTED'
                            AND a.status = 'PENDING_CONFIRMATION'
                            AND a.start_at > clock_timestamp()
                        )
                        OR (
                            n.event_type = 'BOOKING_CONFIRMED'
                            AND a.status = 'CONFIRMED'
                            AND a.start_at > clock_timestamp()
                        )
                        OR (
                            n.event_type = 'BOOKING_CANCELLED'
                            AND a.status = 'CANCELLED'
                        )
                        OR (
                            n.event_type = 'BOOKING_RESCHEDULED'
                            AND a.status IN (
                                'PENDING_CONFIRMATION',
                                'CONFIRMED'
                            )
                            AND a.start_at > clock_timestamp()
                        )
                        OR (
                            n.event_type = 'BOOKING_REMINDER'
                            AND a.status = 'CONFIRMED'
                            AND a.start_at > clock_timestamp()
                            AND n.reminder_offset_minutes IS NOT NULL
                            AND n.scheduled_at =
                                a.start_at - make_interval(
                                    mins => n.reminder_offset_minutes
                                )
                            AND n.scheduled_at <= clock_timestamp()
                        )
                    )
            
                UNION ALL
            
                SELECT
                    c.tenant_id,
                    c.email,
                    c.phone,
                    n.channel
                FROM candidate n
                INNER JOIN financial_payments p
                    ON p.tenant_id = n.tenant_id
                    AND p.id = n.reference_id
                INNER JOIN financial_receivables r
                    ON r.tenant_id = p.tenant_id
                    AND r.id = p.receivable_id
                INNER JOIN appointments a
                    ON a.tenant_id = r.tenant_id
                    AND a.id = r.appointment_id
                INNER JOIN customers c
                    ON c.tenant_id = a.tenant_id
                    AND c.id = a.customer_id
                WHERE n.reference_type = 'PAYMENT'
                    AND n.event_type = 'PAYMENT_RECEIVED'
            
                UNION ALL
            
                SELECT
                    c.tenant_id,
                    c.email,
                    c.phone,
                    n.channel
                FROM candidate n
                INNER JOIN financial_refunds f
                    ON f.tenant_id = n.tenant_id
                    AND f.id = n.reference_id
                INNER JOIN financial_payments p
                    ON p.tenant_id = f.tenant_id
                    AND p.id = f.payment_id
                INNER JOIN financial_receivables r
                    ON r.tenant_id = p.tenant_id
                    AND r.id = p.receivable_id
                INNER JOIN appointments a
                    ON a.tenant_id = r.tenant_id
                    AND a.id = r.appointment_id
                INNER JOIN customers c
                    ON c.tenant_id = a.tenant_id
                    AND c.id = a.customer_id
                WHERE n.reference_type = 'REFUND'
                    AND n.event_type = 'PAYMENT_REFUNDED'
            ),
            destination_parameter AS (
                SELECT CAST(? AS VARCHAR) AS destination
            )
            SELECT EXISTS (
                SELECT 1
                FROM eligible_customers c
                CROSS JOIN destination_parameter d
                WHERE (
                    c.channel = 'EMAIL'
                    AND c.email IS NOT NULL
                    AND length(trim(c.email)) > 0
                    AND (
                        d.destination IS NULL
                        OR trim(c.email) = d.destination
                    )
                )
                OR (
                    c.channel = 'SMS'
                    AND c.phone IS NOT NULL
                    AND length(trim(c.phone)) > 0
                    AND (
                        d.destination IS NULL
                        OR trim(c.phone) = d.destination
                    )
                )
            )
            """;

    private final JdbcTemplate jdbc;

    public JdbcNotificationEligibilityAdapter(
            JdbcTemplate jdbc
    ) {

        this.jdbc = Objects.requireNonNull(jdbc);
    }

    @Override
    public boolean isEligible(
            NotificationOutbox notification,
            Instant now
    ) {

        return evaluate(
                notification,
                null,
                now
        );
    }

    @Override
    public boolean isEligible(
            NotificationOutbox notification,
            NotificationMessage message,
            Instant now
    ) {

        Objects.requireNonNull(notification);
        Objects.requireNonNull(message);

        if (notification.channel() != message.channel()) {

            return false;
        }

        return evaluate(
                notification,
                message.destination(),
                now
        );
    }

    private boolean evaluate(
            NotificationOutbox notification,
            String destination,
            Instant now
    ) {

        Objects.requireNonNull(notification);
        Objects.requireNonNull(now);

        if (!notification.hasActiveClaim(
                notification.claimToken(),
                now
        )) {

            return false;
        }

        if (notification.isExpired(now)) {

            return false;
        }

        Boolean eligible = jdbc.queryForObject(
                ELIGIBILITY_SQL,
                Boolean.class,
                notification.tenantId(),
                notification.id(),
                notification.claimToken(),
                Timestamp.from(now),
                destination
        );

        return Boolean.TRUE.equals(eligible);
    }
}
