package com.spaflow.identity.adapter.out.persistence;

import com.spaflow.identity.application.port.out.CustomerIdentityOutboxRepositoryPort;
import com.spaflow.identity.domain.model.CustomerIdentityOutboxMessage;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcCustomerIdentityOutboxRepositoryAdapter
        implements CustomerIdentityOutboxRepositoryPort {

    private final JdbcTemplate jdbc;

    public JdbcCustomerIdentityOutboxRepositoryAdapter(
            JdbcTemplate jdbc
    ) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional
    public Optional<CustomerIdentityOutboxMessage> claim(
            Instant now,
            Instant leaseUntil
    ) {

        if (!leaseUntil.isAfter(now)) {

            throw new IllegalArgumentException(
                    "Lease inválido."
            );
        }

        UUID leaseId = UUID.randomUUID();

        return jdbc.query(
                        """
                                WITH candidate AS (
                                    SELECT o.id
                                    FROM customer_identity_outbox o
                                    JOIN customer_account_tokens t
                                      ON t.token_hash = o.token_hash
                                     AND t.user_id = o.user_id
                                     AND t.purpose = o.purpose
                                    JOIN customer_accounts a
                                      ON a.user_id = o.user_id
                                    JOIN users u
                                      ON u.id = o.user_id
                                    WHERE (
                                        (
                                            o.status = 'PENDING'
                                            AND o.next_attempt_at <= ?
                                        )
                                        OR
                                        (
                                            o.status = 'PROCESSING'
                                            AND o.lease_until <= ?
                                        )
                                    )
                                      AND o.attempts < 5
                                      AND o.expires_at > ?
                                      AND t.expires_at > ?
                                      AND t.revoked_at IS NULL
                                      AND t.consumed_at IS NULL
                                      AND a.status = 'ACTIVE'
                                      AND u.status = 'ACTIVE'
                                    ORDER BY o.created_at, o.id
                                    LIMIT 1
                                    FOR UPDATE OF o SKIP LOCKED
                                )
                                UPDATE customer_identity_outbox o
                                SET status = 'PROCESSING',
                                    attempts = o.attempts + 1,
                                    lease_id = ?,
                                    lease_until = ?
                                FROM candidate c
                                WHERE o.id = c.id
                                RETURNING
                                    o.id,
                                    o.user_id,
                                    o.lease_id,
                                    o.encrypted_payload,
                                    o.key_version,
                                    o.attempts,
                                    o.expires_at
                                """,
                        (rs, rowNum) ->
                                new CustomerIdentityOutboxMessage(
                                        rs.getObject(
                                                "id",
                                                UUID.class
                                        ),
                                        rs.getObject(
                                                "user_id",
                                                UUID.class
                                        ),
                                        rs.getObject(
                                                "lease_id",
                                                UUID.class
                                        ),
                                        rs.getString(
                                                "encrypted_payload"
                                        ),
                                        rs.getString(
                                                "key_version"
                                        ),
                                        rs.getInt("attempts"),
                                        rs.getTimestamp(
                                                "expires_at"
                                        ).toInstant()
                                ),
                        timestamp(now),
                        timestamp(now),
                        timestamp(now),
                        timestamp(now),
                        leaseId,
                        timestamp(leaseUntil)
                )
                .stream()
                .findFirst();
    }

    @Override
    public boolean isDeliverable(
            UUID id,
            UUID leaseId,
            Instant now
    ) {

        Boolean result = jdbc.queryForObject(
                """
                        SELECT EXISTS (
                            SELECT 1
                            FROM customer_identity_outbox o
                            JOIN customer_account_tokens t
                              ON t.token_hash = o.token_hash
                             AND t.user_id = o.user_id
                             AND t.purpose = o.purpose
                            JOIN customer_accounts a
                              ON a.user_id = o.user_id
                            JOIN users u
                              ON u.id = o.user_id
                            WHERE o.id = ?
                              AND o.lease_id = ?
                              AND o.status = 'PROCESSING'
                              AND o.lease_until > ?
                              AND o.expires_at > ?
                              AND t.expires_at > ?
                              AND t.consumed_at IS NULL
                              AND t.revoked_at IS NULL
                              AND a.status = 'ACTIVE'
                              AND u.status = 'ACTIVE'
                        )
                        """,
                Boolean.class,
                id,
                leaseId,
                timestamp(now),
                timestamp(now),
                timestamp(now)
        );

        return Boolean.TRUE.equals(result);
    }

    @Override
    @Transactional
    public boolean markSent(
            UUID id,
            UUID leaseId,
            Instant now
    ) {

        return jdbc.update(
                """
                        UPDATE customer_identity_outbox
                        SET status = 'SENT',
                            sent_at = ?,
                            lease_id = NULL,
                            lease_until = NULL,
                            encrypted_payload = ''
                        WHERE id = ?
                          AND lease_id = ?
                          AND status = 'PROCESSING'
                        """,
                timestamp(now),
                id,
                leaseId
        ) == 1;
    }

    @Override
    @Transactional
    public boolean markFailure(
            UUID id,
            UUID leaseId,
            Instant now,
            Instant nextAttemptAt
    ) {

        return jdbc.update(
                """
                        UPDATE customer_identity_outbox
                        SET status = CASE
                                WHEN expires_at <= ?
                                    THEN 'CANCELLED'
                                WHEN attempts >= 5
                                    THEN 'FAILED'
                                ELSE 'PENDING'
                            END,
                            encrypted_payload = CASE
                                WHEN expires_at <= ?
                                     OR attempts >= 5
                                    THEN ''
                                ELSE encrypted_payload
                            END,
                            next_attempt_at = ?,
                            lease_id = NULL,
                            lease_until = NULL
                        WHERE id = ?
                          AND lease_id = ?
                          AND status = 'PROCESSING'
                        """,
                timestamp(now),
                timestamp(now),
                timestamp(nextAttemptAt),
                id,
                leaseId
        ) == 1;
    }

    @Override
    @Transactional
    public boolean cancel(
            UUID id,
            UUID leaseId
    ) {

        return jdbc.update(
                """
                        UPDATE customer_identity_outbox
                        SET status = 'CANCELLED',
                            encrypted_payload = '',
                            lease_id = NULL,
                            lease_until = NULL
                        WHERE id = ?
                          AND lease_id = ?
                          AND status = 'PROCESSING'
                        """,
                id,
                leaseId
        ) == 1;
    }

    @Override
    @Transactional
    public int cancelUnavailable(Instant now) {

        return jdbc.update(
                """
                        UPDATE customer_identity_outbox o
                        SET status = CASE
                                WHEN o.expires_at <= ?
                                    THEN 'CANCELLED'
                                WHEN o.attempts >= 5
                                    THEN 'FAILED'
                                ELSE 'CANCELLED'
                            END,
                            encrypted_payload = '',
                            lease_id = NULL,
                            lease_until = NULL
                        WHERE (
                            o.status = 'PENDING'
                            OR (
                                o.status = 'PROCESSING'
                                AND o.lease_until <= ?
                            )
                        )
                          AND (
                              o.expires_at <= ?
                              OR o.attempts >= 5
                              OR NOT EXISTS (
                                  SELECT 1
                                  FROM customer_account_tokens t
                                  JOIN customer_accounts a
                                    ON a.user_id = t.user_id
                                  JOIN users u
                                    ON u.id = t.user_id
                                  WHERE t.token_hash = o.token_hash
                                    AND t.user_id = o.user_id
                                    AND t.purpose = o.purpose
                                    AND t.revoked_at IS NULL
                                    AND t.consumed_at IS NULL
                                    AND t.expires_at > ?
                                    AND a.status = 'ACTIVE'
                                    AND u.status = 'ACTIVE'
                              )
                          )
                        """,
                timestamp(now),
                timestamp(now),
                timestamp(now),
                timestamp(now)
        );
    }

    private static Timestamp timestamp(Instant instant) {

        return Timestamp.from(instant);
    }
}
