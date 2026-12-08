package com.spaflow.notification.adapter.out.persistence;

import com.spaflow.notification.application.port.out.NotificationOutboxRepositoryPort;
import com.spaflow.notification.domain.model.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import static com.spaflow.notification.adapter.out.persistence.NotificationJdbcMapper.*;

@Repository
public class JdbcNotificationOutboxRepositoryAdapter implements NotificationOutboxRepositoryPort {

    private final JdbcTemplate jdbc;

    public JdbcNotificationOutboxRepositoryAdapter(
            JdbcTemplate jdbc
    ) {

        this.jdbc = jdbc;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean insertIfAbsent(
            NotificationOutbox notification
    ) {

        Objects.requireNonNull(notification);

        if (notification.status()
                != NotificationStatus.PENDING) {

            throw new IllegalArgumentException(
                    "New notification must be pending"
            );
        }

        return jdbc.update("""
                        INSERT INTO notification_outbox (
                            id,
                            tenant_id,
                            event_type,
                            channel,
                            reference_type,
                            reference_id,
                            reference_revision,
                            template_id,
                            idempotency_key,
                            encrypted_payload,
                            encryption_key_version,
                            status,
                            attempts,
                            max_attempts,
                            scheduled_at,
                            next_attempt_at,
                            expires_at,
                            claim_token,
                            locked_until,
                            sent_at,
                            finished_at,
                            last_error_code,
                            created_at,
                            updated_at
                        )
                        VALUES (
                            ?, ?, ?, ?, ?, ?,
                            ?, ?, ?, ?, ?, ?,
                            ?, ?, ?, ?, ?, ?,
                            ?, ?, ?, ?, ?, ?
                        )
                        ON CONFLICT (
                            tenant_id,
                            event_type,
                            channel,
                            idempotency_key
                        )
                        DO NOTHING
                        """,
                notification.id(),
                notification.tenantId(),
                notification.eventType().name(),
                notification.channel().name(),
                notification.reference().type().name(),
                notification.reference().id(),
                notification.reference().revision(),
                notification.templateId(),
                notification.idempotencyKey(),
                notification.payload().ciphertext(),
                notification.payload().keyVersion(),
                notification.status().name(),
                notification.attempts(),
                notification.maxAttempts(),
                timestamp(notification.scheduledAt()),
                timestamp(notification.nextAttemptAt()),
                timestamp(notification.expiresAt()),
                notification.claimToken(),
                timestamp(notification.lockedUntil()),
                timestamp(notification.sentAt()),
                timestamp(notification.finishedAt()),
                notification.lastErrorCode(),
                timestamp(notification.createdAt()),
                timestamp(notification.updatedAt())
        ) == 1;
    }

    @Override
    public Optional<NotificationOutbox> findById(
            UUID tenantId,
            UUID notificationId
    ) {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(notificationId);

        return jdbc.query("""
                        SELECT *
                          FROM notification_outbox
                         WHERE tenant_id = ?
                           AND id = ?
                        """,
                NotificationJdbcMapper::outbox,
                tenantId,
                notificationId
        ).stream().findFirst();
    }

    @Override
    public Optional<NotificationOutbox> findByIdempotencyKey(
            UUID tenantId,
            NotificationEventType eventType,
            NotificationChannel channel,
            String idempotencyKey
    ) {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(eventType);
        Objects.requireNonNull(channel);
        Objects.requireNonNull(idempotencyKey);

        return jdbc.query("""
                        SELECT *
                          FROM notification_outbox
                         WHERE tenant_id = ?
                           AND event_type = ?
                           AND channel = ?
                           AND idempotency_key = ?
                        """,
                NotificationJdbcMapper::outbox,
                tenantId,
                eventType.name(),
                channel.name(),
                idempotencyKey
        ).stream().findFirst();
    }

    @Override
    public List<NotificationOutbox> findByReference(
            UUID tenantId,
            NotificationReferenceType referenceType,
            UUID referenceId,
            int limit,
            long offset
    ) {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(referenceType);
        Objects.requireNonNull(referenceId);

        validatePagination(limit, offset);

        return jdbc.query("""
                        SELECT *
                          FROM notification_outbox
                         WHERE tenant_id = ?
                           AND reference_type = ?
                           AND reference_id = ?
                         ORDER BY created_at DESC, id DESC
                         LIMIT ?
                        OFFSET ?
                        """,
                NotificationJdbcMapper::outbox,
                tenantId,
                referenceType.name(),
                referenceId,
                limit,
                offset
        );
    }

    @Override
    public List<NotificationOutbox> findAll(
            UUID tenantId,
            NotificationEventType eventType,
            NotificationChannel channel,
            NotificationStatus status,
            int limit,
            long offset
    ) {

        Objects.requireNonNull(tenantId);

        validatePagination(limit, offset);

        return jdbc.query("""
                        WITH filters AS (
                            SELECT
                                CAST(? AS UUID) AS tenant_id,
                                CAST(? AS VARCHAR) AS event_type,
                                CAST(? AS VARCHAR) AS channel,
                                CAST(? AS VARCHAR) AS status
                        )
                        SELECT n.*
                          FROM notification_outbox n
                         CROSS JOIN filters f
                         WHERE n.tenant_id = f.tenant_id
                           AND (
                               f.event_type IS NULL
                               OR n.event_type = f.event_type
                           )
                           AND (
                               f.channel IS NULL
                               OR n.channel = f.channel
                           )
                           AND (
                               f.status IS NULL
                               OR n.status = f.status
                           )
                         ORDER BY n.created_at DESC, n.id DESC
                         LIMIT ?
                        OFFSET ?
                        """,
                NotificationJdbcMapper::outbox,
                tenantId,
                enumName(eventType),
                enumName(channel),
                enumName(status),
                limit,
                offset
        );
    }
}
