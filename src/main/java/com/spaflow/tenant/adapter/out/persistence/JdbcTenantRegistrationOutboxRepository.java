package com.spaflow.tenant.adapter.out.persistence;

import com.spaflow.notification.domain.model.EncryptedNotificationPayload;
import com.spaflow.tenant.application.port.out.TenantRegistrationOutboxPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcTenantRegistrationOutboxRepository
        implements TenantRegistrationOutboxPort {

    private final JdbcTemplate jdbc;

    public JdbcTenantRegistrationOutboxRepository(
            JdbcTemplate jdbc
    ) {

        this.jdbc = jdbc;
    }

    @Override
    public void enqueue(
            UUID messageId,
            UUID verificationId,
            EncryptedNotificationPayload payload
    ) {

        jdbc.update(
                """
                        INSERT INTO public.tenant_registration_outbox
                        (
                            id,
                            verification_id,
                            encrypted_payload,
                            key_version
                        )
                        VALUES (?, ?, ?, ?)
                        """,
                messageId,
                verificationId,
                payload.ciphertext(),
                payload.keyVersion()
        );
    }

    @Override
    public void cleanupUnavailable() {

        jdbc.update(
                """
                        UPDATE public.tenant_registration_outbox o
                        SET status = 'CANCELLED',
                            encrypted_payload = NULL,
                            key_version = NULL,
                            lease_id = NULL,
                            lease_until = NULL
                        FROM public.tenant_registration_verifications v
                        JOIN public.tenant_registration_requests r
                            ON r.id = v.registration_id
                        WHERE o.verification_id = v.id
                          AND o.status IN ('PENDING', 'PROCESSING')
                          AND (
                              v.consumed_at IS NOT NULL
                              OR v.revoked_at IS NOT NULL
                              OR v.expires_at <= clock_timestamp()
                              OR r.status <>
                                  'PENDING_EMAIL_VERIFICATION'
                          )
                        """
        );

        jdbc.update(
                """
                        UPDATE public.tenant_registration_outbox
                        SET status = 'FAILED',
                            encrypted_payload = NULL,
                            key_version = NULL,
                            lease_id = NULL,
                            lease_until = NULL
                        WHERE status = 'PROCESSING'
                          AND attempts >= 5
                          AND lease_until <= clock_timestamp()
                        """
        );
    }

    @Override
    public Optional<ClaimedMessage> claim() {

        UUID leaseId =
                UUID.randomUUID();

        return jdbc.query(
                """
                        WITH candidate AS (
                        
                            SELECT
                                o.id,
                                v.registration_id
                        
                            FROM public.tenant_registration_outbox o
                        
                            JOIN public.tenant_registration_verifications v
                                ON v.id = o.verification_id
                        
                            JOIN public.tenant_registration_requests r
                                ON r.id = v.registration_id
                        
                            WHERE o.attempts < 5
                        
                              AND (
                                  (
                                      o.status = 'PENDING'
                                      AND o.next_attempt_at
                                          <= clock_timestamp()
                                  )
                                  OR
                                  (
                                      o.status = 'PROCESSING'
                                      AND o.lease_until
                                          <= clock_timestamp()
                                  )
                              )
                        
                              AND v.consumed_at IS NULL
                              AND v.revoked_at IS NULL
                              AND v.expires_at > clock_timestamp()
                              AND r.status =
                                  'PENDING_EMAIL_VERIFICATION'
                        
                            ORDER BY
                                o.next_attempt_at,
                                o.created_at
                        
                            LIMIT 1
                        
                            FOR UPDATE OF o SKIP LOCKED
                        )
                        
                        UPDATE public.tenant_registration_outbox o
                        SET status = 'PROCESSING',
                            attempts = attempts + 1,
                            lease_id = ?,
                            lease_until =
                                clock_timestamp() + interval '2 minutes'
                        
                        FROM candidate c
                        
                        WHERE o.id = c.id
                        
                        RETURNING
                            o.id,
                            c.registration_id,
                            o.lease_id,
                            o.attempts,
                            o.encrypted_payload,
                            o.key_version
                        """,
                (rs, rowNum) ->
                        new ClaimedMessage(
                                rs.getObject("id", UUID.class),
                                rs.getObject(
                                        "registration_id",
                                        UUID.class
                                ),
                                rs.getObject(
                                        "lease_id",
                                        UUID.class
                                ),
                                rs.getInt("attempts"),
                                new EncryptedNotificationPayload(
                                        rs.getString(
                                                "encrypted_payload"
                                        ),
                                        rs.getString(
                                                "key_version"
                                        )
                                )
                        ),
                leaseId
        ).stream().findFirst();
    }

    @Override
    public boolean isDeliverable(
            UUID messageId,
            UUID leaseId
    ) {

        Boolean result = jdbc.queryForObject(
                """
                        SELECT EXISTS (
                        
                            SELECT 1
                        
                            FROM public.tenant_registration_outbox o
                        
                            JOIN public.tenant_registration_verifications v
                                ON v.id = o.verification_id
                        
                            JOIN public.tenant_registration_requests r
                                ON r.id = v.registration_id
                        
                            WHERE o.id = ?
                              AND o.lease_id = ?
                              AND o.status = 'PROCESSING'
                              AND o.lease_until > clock_timestamp()
                              AND v.consumed_at IS NULL
                              AND v.revoked_at IS NULL
                              AND v.expires_at > clock_timestamp()
                              AND r.status =
                                  'PENDING_EMAIL_VERIFICATION'
                        )
                        """,
                Boolean.class,
                messageId,
                leaseId
        );

        return Boolean.TRUE.equals(result);
    }

    @Override
    public boolean markSent(
            UUID messageId,
            UUID leaseId
    ) {

        return jdbc.update(
                """
                        UPDATE public.tenant_registration_outbox
                        
                        SET status = 'SENT',
                            sent_at = clock_timestamp(),
                            encrypted_payload = NULL,
                            key_version = NULL,
                            lease_id = NULL,
                            lease_until = NULL
                        
                        WHERE id = ?
                          AND lease_id = ?
                          AND status = 'PROCESSING'
                          AND lease_until > clock_timestamp()
                        """,
                messageId,
                leaseId
        ) == 1;
    }

    @Override
    public void markFailure(
            UUID messageId,
            UUID leaseId,
            int delaySeconds
    ) {

        jdbc.update(
                """
                        UPDATE public.tenant_registration_outbox
                        
                        SET status = CASE
                                WHEN attempts >= 5 THEN 'FAILED'
                                ELSE 'PENDING'
                            END,
                        
                            encrypted_payload = CASE
                                WHEN attempts >= 5 THEN NULL
                                ELSE encrypted_payload
                            END,
                        
                            key_version = CASE
                                WHEN attempts >= 5 THEN NULL
                                ELSE key_version
                            END,
                        
                            next_attempt_at =
                                clock_timestamp()
                                + (?::integer * interval '1 second'),
                        
                            lease_id = NULL,
                            lease_until = NULL
                        
                        WHERE id = ?
                          AND lease_id = ?
                          AND status = 'PROCESSING'
                          AND lease_until > clock_timestamp()
                        """,
                delaySeconds,
                messageId,
                leaseId
        );
    }

    @Override
    public void cancel(
            UUID messageId,
            UUID leaseId
    ) {

        jdbc.update(
                """
                        UPDATE public.tenant_registration_outbox
                        
                        SET status = 'CANCELLED',
                            encrypted_payload = NULL,
                            key_version = NULL,
                            lease_id = NULL,
                            lease_until = NULL
                        
                        WHERE id = ?
                          AND lease_id = ?
                          AND status = 'PROCESSING'
                          AND lease_until > clock_timestamp()
                        """,
                messageId,
                leaseId
        );
    }
}
