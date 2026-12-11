package com.spaflow.identity.adapter.out.persistence;

import com.spaflow.identity.application.port.out.CustomerCredentialMutationPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Repository
public class JdbcCustomerCredentialMutationAdapter
        implements CustomerCredentialMutationPort {

    private final JdbcTemplate jdbc;

    public JdbcCustomerCredentialMutationAdapter(
            JdbcTemplate jdbc
    ) {

        this.jdbc = jdbc;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean replacePassword(
            UUID userId,
            String expectedPasswordHash,
            String newPasswordHash,
            Instant updatedAt
    ) {

        Objects.requireNonNull(userId);
        Objects.requireNonNull(expectedPasswordHash);
        Objects.requireNonNull(newPasswordHash);
        Objects.requireNonNull(updatedAt);

        Timestamp timestamp =
                Timestamp.from(updatedAt);

        return jdbc.update(
                """
                        UPDATE users
                        SET password_hash = ?,
                            updated_at = ?,
                            access_tokens_revoked_before =
                                GREATEST(
                                    access_tokens_revoked_before,
                                    ?
                                )
                        WHERE id = ?
                          AND password_hash = ?
                          AND status = 'ACTIVE'
                          AND email_verified_at IS NOT NULL
                          AND EXISTS (
                              SELECT 1
                              FROM customer_accounts a
                              WHERE a.user_id = users.id
                                AND a.status = 'ACTIVE'
                          )
                        """,
                newPasswordHash,
                timestamp,
                timestamp,
                userId,
                expectedPasswordHash
        ) == 1;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean verifyEmailAndSetPassword(
            UUID userId,
            String expectedEmail,
            String expectedPasswordHash,
            String newPasswordHash,
            Instant verifiedAt
    ) {

        Objects.requireNonNull(userId);
        Objects.requireNonNull(expectedEmail);
        Objects.requireNonNull(expectedPasswordHash);
        Objects.requireNonNull(newPasswordHash);
        Objects.requireNonNull(verifiedAt);

        Timestamp timestamp =
                Timestamp.from(verifiedAt);

        return jdbc.update(
                """
                        UPDATE users
                        SET email_verified_at = ?,
                            password_hash = ?,
                            updated_at = ?,
                            access_tokens_revoked_before =
                                GREATEST(
                                    access_tokens_revoked_before,
                                    ?
                                )
                        WHERE id = ?
                          AND email = ?
                          AND password_hash = ?
                          AND status = 'ACTIVE'
                          AND email_verified_at IS NULL
                          AND EXISTS (
                              SELECT 1
                              FROM customer_accounts a
                              WHERE a.user_id = users.id
                                AND a.status = 'ACTIVE'
                          )
                          AND NOT EXISTS (
                              SELECT 1
                              FROM tenant_memberships m
                              WHERE m.user_id = users.id
                          )
                          AND NOT EXISTS (
                              SELECT 1
                              FROM platform_access_memberships p
                              WHERE p.user_id = users.id
                          )
                        """,
                timestamp,
                newPasswordHash,
                timestamp,
                timestamp,
                userId,
                expectedEmail,
                expectedPasswordHash
        ) == 1;
    }
}
