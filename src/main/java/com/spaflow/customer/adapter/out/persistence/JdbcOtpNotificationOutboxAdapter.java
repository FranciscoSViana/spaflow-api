package com.spaflow.customer.adapter.out.persistence;

import com.spaflow.customer.application.port.out.OtpNotificationOutboxRepositoryPort;
import com.spaflow.customer.domain.model.VerificationChannel;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

@Repository
public class JdbcOtpNotificationOutboxAdapter
        implements OtpNotificationOutboxRepositoryPort {

    private final JdbcTemplate jdbc;

    public JdbcOtpNotificationOutboxAdapter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void enqueue(
            UUID id,
            UUID tenantId,
            UUID verificationId,
            VerificationChannel channel,
            String encryptedPayload,
            String keyVersion,
            Instant expiresAt
    ) {
        jdbc.update(
                """
                        INSERT INTO otp_notification_outbox (
                            id, tenant_id, verification_id,
                            channel, encrypted_payload,
                            encryption_key_version, expires_at
                        )
                        VALUES (?, ?, ?, ?, ?, ?, ?)
                        """,
                id,
                tenantId,
                verificationId,
                channel.name(),
                encryptedPayload,
                keyVersion,
                Timestamp.from(expiresAt)
        );
    }

    @Override
    public void cancelPending(
            UUID tenantId,
            UUID verificationId
    ) {
        jdbc.update(
                """
                        UPDATE otp_notification_outbox
                        SET status = 'CANCELLED',
                            locked_until = NULL
                        WHERE tenant_id = ?
                          AND verification_id = ?
                          AND status = 'PENDING'
                        """,
                tenantId,
                verificationId
        );
    }
}
