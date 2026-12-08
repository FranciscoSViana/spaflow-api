package com.spaflow.notification.adapter.out.persistence;

import com.spaflow.notification.application.port.out.NotificationDispatchPort;
import com.spaflow.notification.domain.model.NotificationAttempt;
import com.spaflow.notification.domain.model.NotificationAttemptOutcome;
import com.spaflow.notification.domain.model.NotificationOutbox;
import com.spaflow.notification.domain.model.NotificationStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static com.spaflow.notification.adapter.out.persistence.NotificationJdbcMapper.timestamp;

@Repository
public class JdbcNotificationDispatchAdapter implements NotificationDispatchPort {

    private static final int MAX_BATCH_SIZE = 100;

    private final JdbcTemplate jdbc;

    public JdbcNotificationDispatchAdapter(
            JdbcTemplate jdbc
    ) {

        this.jdbc = jdbc;
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public List<NotificationOutbox> claim(
            int batchSize,
            Duration leaseDuration
    ) {

        validateBatchSize(batchSize);
        validateLease(leaseDuration);

        List<NotificationOutbox> candidates = jdbc.query("""
                        SELECT *
                          FROM notification_outbox
                         WHERE status IN ('PENDING', 'RETRY')
                           AND attempts < max_attempts
                           AND next_attempt_at <= clock_timestamp()
                           AND expires_at > clock_timestamp()
                         ORDER BY next_attempt_at, created_at, id
                         LIMIT ?
                           FOR UPDATE SKIP LOCKED
                        """,
                NotificationJdbcMapper::outbox,
                batchSize
        );

        List<NotificationOutbox> claimed =
                new ArrayList<>(candidates.size());

        for (NotificationOutbox candidate : candidates) {

            Instant now = databaseNow();

            if (!candidate.canBeClaimed(now)) {

                continue;
            }

            NotificationOutbox updated = candidate.claim(
                    UUID.randomUUID(),
                    leaseDuration,
                    now
            );

            int affected = jdbc.update("""
                            UPDATE notification_outbox
                               SET status = 'PROCESSING',
                                   attempts = ?,
                                   claim_token = ?,
                                   locked_until = ?,
                                   updated_at = ?
                             WHERE tenant_id = ?
                               AND id = ?
                               AND status = ?
                               AND attempts = ?
                            """,
                    updated.attempts(),
                    updated.claimToken(),
                    timestamp(updated.lockedUntil()),
                    timestamp(updated.updatedAt()),
                    updated.tenantId(),
                    updated.id(),
                    candidate.status().name(),
                    candidate.attempts()
            );

            if (affected != 1) {

                throw new IllegalStateException(
                        "Notification claim update failed"
                );
            }

            claimed.add(updated);
        }

        return List.copyOf(claimed);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public boolean completeAttempt(
            NotificationOutbox claimedNotification,
            NotificationOutbox completedNotification,
            NotificationAttempt attempt
    ) {

        validateTransition(
                claimedNotification,
                completedNotification,
                attempt
        );

        if (attempt.outcome()
                == NotificationAttemptOutcome.LEASE_EXPIRED) {

            throw new IllegalArgumentException(
                    "Lease recovery requires recovery operation"
            );
        }

        int affected = updateProcessing(
                claimedNotification,
                completedNotification,
                false
        );

        if (affected == 0) {

            return false;
        }

        insertAttempt(attempt);

        return true;
    }

    @Override
    @Transactional(readOnly = true)
    public List<NotificationOutbox> findExpiredClaims(
            int batchSize
    ) {

        validateBatchSize(batchSize);

        return jdbc.query("""
                        SELECT *
                          FROM notification_outbox
                         WHERE status = 'PROCESSING'
                           AND locked_until <= clock_timestamp()
                         ORDER BY locked_until, id
                         LIMIT ?
                        """,
                NotificationJdbcMapper::outbox,
                batchSize
        );
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public boolean recoverExpiredClaim(
            NotificationOutbox expiredClaim,
            NotificationOutbox recoveredNotification,
            NotificationAttempt attempt
    ) {

        validateTransition(
                expiredClaim,
                recoveredNotification,
                attempt
        );

        if (attempt.outcome()
                != NotificationAttemptOutcome.LEASE_EXPIRED) {

            throw new IllegalArgumentException(
                    "Invalid lease recovery outcome"
            );
        }

        int affected = updateProcessing(
                expiredClaim,
                recoveredNotification,
                true
        );

        if (affected == 0) {

            return false;
        }

        insertAttempt(attempt);

        return true;
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public int cancelExpiredNotifications(
            int batchSize
    ) {

        validateBatchSize(batchSize);

        return jdbc.update("""
                        WITH candidates AS (
                            SELECT tenant_id, id
                              FROM notification_outbox
                             WHERE status IN ('PENDING', 'RETRY')
                               AND expires_at <= clock_timestamp()
                             ORDER BY expires_at, id
                             LIMIT ?
                               FOR UPDATE SKIP LOCKED
                        ),
                        current_time_value AS (
                            SELECT clock_timestamp() AS now
                        )
                        UPDATE notification_outbox n
                           SET status = 'CANCELLED',
                               finished_at = t.now,
                               updated_at = t.now,
                               last_error_code = 'NOTIFICATION_EXPIRED'
                          FROM candidates c
                         CROSS JOIN current_time_value t
                         WHERE n.tenant_id = c.tenant_id
                           AND n.id = c.id
                        """,
                batchSize
        );
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public boolean cancelPending(
            UUID tenantId,
            UUID notificationId,
            String reason,
            Instant now
    ) {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(notificationId);
        Objects.requireNonNull(now);

        if (reason == null
                || !reason.matches("[A-Z0-9_]{1,64}")) {

            throw new IllegalArgumentException(
                    "Invalid cancellation reason"
            );
        }

        return jdbc.update("""
                        UPDATE notification_outbox
                           SET status = 'CANCELLED',
                               finished_at = ?,
                               updated_at = ?,
                               last_error_code = ?
                         WHERE tenant_id = ?
                           AND id = ?
                           AND status IN ('PENDING', 'RETRY')
                           AND updated_at <= ?
                        """,
                timestamp(now),
                timestamp(now),
                reason,
                tenantId,
                notificationId,
                timestamp(now)
        ) == 1;
    }

    private int updateProcessing(
            NotificationOutbox original,
            NotificationOutbox updated,
            boolean expiredLease
    ) {

        String leaseCondition = expiredLease
                ? "locked_until <= clock_timestamp()"
                : "locked_until > clock_timestamp()";

        String sql = """
                UPDATE notification_outbox
                   SET status = ?,
                       next_attempt_at = ?,
                       claim_token = NULL,
                       locked_until = NULL,
                       sent_at = ?,
                       finished_at = ?,
                       last_error_code = ?,
                       updated_at = ?
                 WHERE tenant_id = ?
                   AND id = ?
                   AND status = 'PROCESSING'
                   AND claim_token = ?
                   AND attempts = ?
                   AND updated_at <= ?
                   AND
                """ + leaseCondition;

        return jdbc.update(
                sql,
                updated.status().name(),
                timestamp(updated.nextAttemptAt()),
                timestamp(updated.sentAt()),
                timestamp(updated.finishedAt()),
                updated.lastErrorCode(),
                timestamp(updated.updatedAt()),
                original.tenantId(),
                original.id(),
                original.claimToken(),
                original.attempts(),
                timestamp(updated.updatedAt())
        );
    }

    private void insertAttempt(
            NotificationAttempt attempt
    ) {

        jdbc.update("""
                        INSERT INTO notification_attempts (
                            id,
                            tenant_id,
                            notification_id,
                            attempt_number,
                            claim_token,
                            outcome,
                            error_code,
                            started_at,
                            finished_at
                        )
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                attempt.id(),
                attempt.tenantId(),
                attempt.notificationId(),
                attempt.attemptNumber(),
                attempt.claimToken(),
                attempt.outcome().name(),
                attempt.errorCode(),
                timestamp(attempt.startedAt()),
                timestamp(attempt.finishedAt())
        );
    }

    private void validateTransition(
            NotificationOutbox original,
            NotificationOutbox updated,
            NotificationAttempt attempt
    ) {

        Objects.requireNonNull(original);
        Objects.requireNonNull(updated);
        Objects.requireNonNull(attempt);

        if (original.status()
                != NotificationStatus.PROCESSING) {

            throw new IllegalArgumentException(
                    "Original notification must be processing"
            );
        }

        if (!original.id().equals(updated.id())
                || !original.tenantId().equals(updated.tenantId())
                || original.attempts() != updated.attempts()
                || original.eventType() != updated.eventType()
                || original.channel() != updated.channel()
                || !original.reference().equals(updated.reference())
                || !original.templateId().equals(updated.templateId())
                || !original.payload().equals(updated.payload())
                || !original.idempotencyKey()
                .equals(updated.idempotencyKey())
                || original.maxAttempts() != updated.maxAttempts()
                || !original.createdAt().equals(updated.createdAt())
                || !original.scheduledAt().equals(updated.scheduledAt())
                || !original.expiresAt().equals(updated.expiresAt())
                || updated.updatedAt().isBefore(original.updatedAt())
                || updated.claimToken() != null
                || updated.lockedUntil() != null) {

            throw new IllegalArgumentException(
                    "Invalid notification transition"
            );
        }

        if (!original.tenantId().equals(attempt.tenantId())
                || !original.id().equals(attempt.notificationId())
                || !original.claimToken().equals(attempt.claimToken())
                || original.attempts() != attempt.attemptNumber()
                || !original.updatedAt().equals(attempt.startedAt())
                || !updated.updatedAt().equals(attempt.finishedAt())) {

            throw new IllegalArgumentException(
                    "Attempt does not match notification claim"
            );
        }

        boolean validOutcome = switch (attempt.outcome()) {

            case SENT -> updated.status() == NotificationStatus.SENT;

            case RETRYABLE_FAILURE, LEASE_EXPIRED -> updated.status() == NotificationStatus.RETRY
                    || updated.status()
                    == NotificationStatus.FAILED;

            case PERMANENT_FAILURE -> updated.status() == NotificationStatus.FAILED;

            case CANCELLED -> updated.status() == NotificationStatus.CANCELLED;
        };

        if (!validOutcome) {

            throw new IllegalArgumentException(
                    "Attempt outcome does not match notification status"
            );
        }
    }

    private Instant databaseNow() {

        Timestamp timestamp = jdbc.queryForObject(
                "SELECT clock_timestamp()",
                Timestamp.class
        );

        return Objects.requireNonNull(timestamp)
                .toInstant();
    }

    private void validateBatchSize(int batchSize) {

        if (batchSize < 1 || batchSize > MAX_BATCH_SIZE) {

            throw new IllegalArgumentException(
                    "Invalid notification batch size"
            );
        }
    }

    private void validateLease(Duration leaseDuration) {

        Objects.requireNonNull(leaseDuration);

        if (leaseDuration.compareTo(
                NotificationOutbox.MIN_LEASE
        ) < 0 || leaseDuration.compareTo(
                NotificationOutbox.MAX_LEASE
        ) > 0) {

            throw new IllegalArgumentException(
                    "Invalid notification lease duration"
            );
        }
    }
}
