package com.spaflow.customer.adapter.out.persistence;

import com.spaflow.customer.application.port.out.OtpNotificationDispatchPort;
import com.spaflow.customer.domain.model.OtpNotification;
import com.spaflow.customer.domain.model.VerificationChannel;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Repository
public class JdbcOtpNotificationDispatchAdapter
        implements OtpNotificationDispatchPort {

    private final JdbcTemplate jdbc;

    public JdbcOtpNotificationDispatchAdapter(
            JdbcTemplate jdbc
    ) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional
    public List<OtpNotification> claim(
            int batchSize,
            Duration leaseDuration
    ) {

        if (batchSize < 1 || batchSize > 100) {
            throw new IllegalArgumentException(
                    "Tamanho do lote inválido"
            );
        }

        if (leaseDuration == null
                || leaseDuration.toSeconds() < 1
                || leaseDuration.toSeconds() > 600) {

            throw new IllegalArgumentException(
                    "Tempo de processamento inválido"
            );
        }

        UUID claimToken = UUID.randomUUID();

        return jdbc.query(
                """
                        WITH candidates AS (
                            SELECT id
                            FROM otp_notification_outbox
                            WHERE status = 'PENDING'
                              AND next_attempt_at <= clock_timestamp()
                              AND expires_at > clock_timestamp()
                              AND attempts < max_attempts
                            ORDER BY next_attempt_at, created_at, id
                            LIMIT ?
                            FOR UPDATE SKIP LOCKED
                        )
                        UPDATE otp_notification_outbox o
                        SET status = 'PROCESSING',
                            attempts = o.attempts + 1,
                            claim_token = ?,
                            locked_until = clock_timestamp()
                                + (? * INTERVAL '1 second')
                        FROM candidates c
                        WHERE o.id = c.id
                        RETURNING o.*
                        """,
                (rs, rowNum) -> new OtpNotification(
                        rs.getObject("id", UUID.class),
                        rs.getObject("tenant_id", UUID.class),
                        rs.getObject("verification_id", UUID.class),
                        VerificationChannel.valueOf(
                                rs.getString("channel")
                        ),
                        rs.getString("encrypted_payload"),
                        rs.getString("encryption_key_version"),
                        rs.getInt("attempts"),
                        rs.getInt("max_attempts"),
                        rs.getTimestamp("expires_at").toInstant(),
                        rs.getObject("claim_token", UUID.class),
                        rs.getTimestamp("locked_until").toInstant()
                ),
                batchSize,
                claimToken,
                leaseDuration.toSeconds()
        );
    }

    @Override
    public boolean markSent(
            UUID id,
            UUID claimToken
    ) {

        return jdbc.update(
                """
                        UPDATE otp_notification_outbox
                        SET status = 'SENT',
                            sent_at = clock_timestamp(),
                            claim_token = NULL,
                            locked_until = NULL,
                            last_error_code = NULL
                        WHERE id = ?
                          AND claim_token = ?
                          AND status = 'PROCESSING'
                          AND locked_until > clock_timestamp()
                        """,
                id,
                claimToken
        ) == 1;
    }

    @Override
    public boolean scheduleRetry(
            UUID id,
            UUID claimToken,
            Instant nextAttemptAt,
            String errorCode
    ) {

        return jdbc.update(
                """
                        UPDATE otp_notification_outbox
                        SET status = CASE
                                WHEN expires_at <= clock_timestamp()
                                    THEN 'CANCELLED'
                                WHEN attempts >= max_attempts
                                    THEN 'FAILED'
                                WHEN ? >= expires_at
                                    THEN 'CANCELLED'
                                ELSE 'PENDING'
                            END,
                            next_attempt_at = ?,
                            last_error_code = ?,
                            claim_token = NULL,
                            locked_until = NULL
                        WHERE id = ?
                          AND claim_token = ?
                          AND status = 'PROCESSING'
                          AND locked_until > clock_timestamp()
                        """,
                Timestamp.from(nextAttemptAt),
                Timestamp.from(nextAttemptAt),
                errorCode,
                id,
                claimToken
        ) == 1;
    }

    @Override
    public boolean markFailed(
            UUID id,
            UUID claimToken,
            String errorCode
    ) {

        return finish(
                id,
                claimToken,
                "FAILED",
                errorCode
        );
    }

    @Override
    public boolean markCancelled(
            UUID id,
            UUID claimToken,
            String reason
    ) {

        return finish(
                id,
                claimToken,
                "CANCELLED",
                reason
        );
    }

    private boolean finish(
            UUID id,
            UUID claimToken,
            String status,
            String errorCode
    ) {

        return jdbc.update(
                """
                        UPDATE otp_notification_outbox
                        SET status = ?,
                            last_error_code = ?,
                            claim_token = NULL,
                            locked_until = NULL
                        WHERE id = ?
                          AND claim_token = ?
                          AND status = 'PROCESSING'
                          AND locked_until > clock_timestamp()
                        """,
                status,
                errorCode,
                id,
                claimToken
        ) == 1;
    }

    @Override
    public int recoverExpiredClaims() {

        return jdbc.update(
                """
                        UPDATE otp_notification_outbox
                        SET status = CASE
                                WHEN expires_at <= clock_timestamp()
                                    THEN 'CANCELLED'
                                WHEN attempts >= max_attempts
                                    THEN 'FAILED'
                                ELSE 'PENDING'
                            END,
                            next_attempt_at = clock_timestamp(),
                            claim_token = NULL,
                            locked_until = NULL,
                            last_error_code = 'LEASE_EXPIRED'
                        WHERE status = 'PROCESSING'
                          AND locked_until <= clock_timestamp()
                        """
        );
    }

    @Override
    public int cancelExpiredNotifications() {

        return jdbc.update(
                """
                        UPDATE otp_notification_outbox
                        SET status = 'CANCELLED',
                            claim_token = NULL,
                            locked_until = NULL,
                            last_error_code = 'OTP_EXPIRED'
                        WHERE expires_at <= clock_timestamp()
                          AND (
                              status = 'PENDING'
                              OR (
                                  status = 'PROCESSING'
                                  AND locked_until <= clock_timestamp()
                              )
                          )
                        """
        );
    }
}
