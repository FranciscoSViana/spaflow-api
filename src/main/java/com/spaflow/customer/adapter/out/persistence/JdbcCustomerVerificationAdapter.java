package com.spaflow.customer.adapter.out.persistence;

import com.spaflow.customer.application.port.out.CustomerVerificationRepositoryPort;
import com.spaflow.customer.domain.model.VerificationChannel;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcCustomerVerificationAdapter implements CustomerVerificationRepositoryPort {

    private final JdbcTemplate jdbc;

    public JdbcCustomerVerificationAdapter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static final RowMapper<Verification> MAPPER =
            (rs, rowNum) -> new Verification(
                    rs.getObject("id", UUID.class),
                    rs.getObject("tenant_id", UUID.class),
                    rs.getString("full_name"),
                    rs.getString("email"),
                    rs.getString("phone"),
                    VerificationChannel.valueOf(
                            rs.getString("verification_channel")
                    ),
                    selectedCodeHash(rs),
                    selectedVerifiedAt(rs),
                    rs.getInt("attempts"),
                    rs.getInt("resend_count"),
                    rs.getTimestamp("expires_at").toInstant(),
                    rs.getTimestamp("last_sent_at").toInstant(),
                    rs.getString("verification_token_hash"),
                    nullableInstant(rs, "token_expires_at"),
                    nullableInstant(rs, "consumed_at")
            );

    private static String selectedCodeHash(ResultSet rs)
            throws SQLException {

        String channel = rs.getString("verification_channel");

        return "EMAIL".equals(channel)
                ? rs.getString("email_code_hash")
                : rs.getString("sms_code_hash");
    }

    private static Instant selectedVerifiedAt(ResultSet rs)
            throws SQLException {

        String channel = rs.getString("verification_channel");

        return nullableInstant(
                rs,
                "EMAIL".equals(channel)
                        ? "email_verified_at"
                        : "sms_verified_at"
        );
    }

    private static Instant nullableInstant(
            ResultSet rs,
            String column
    ) throws SQLException {

        Timestamp timestamp = rs.getTimestamp(column);

        return timestamp == null
                ? null
                : timestamp.toInstant();
    }

    @Override
    public void create(
            UUID id,
            UUID tenantId,
            String fullName,
            String email,
            String phone,
            VerificationChannel channel,
            String codeHash,
            Instant expiresAt
    ) {

        jdbc.update(
                """
                        INSERT INTO public_customer_verifications (
                            id,
                            tenant_id,
                            full_name,
                            email,
                            phone,
                            verification_channel,
                            email_code_hash,
                            sms_code_hash,
                            expires_at,
                            purpose,
                            booking_id
                        )
                        VALUES (
                            ?, ?, ?, ?, ?, ?, ?, ?, ?,
                            'BOOKING_CREATION',
                            NULL
                        )
                        """,
                id,
                tenantId,
                fullName,
                email,
                phone,
                channel.name(),
                channel == VerificationChannel.EMAIL
                        ? codeHash : null,
                channel == VerificationChannel.SMS
                        ? codeHash : null,
                Timestamp.from(expiresAt)
        );
    }

    @Override
    public Optional<Verification> find(
            UUID tenantId,
            UUID verificationId
    ) {

        return jdbc.query(
                """
                        SELECT *
                        FROM public_customer_verifications
                        WHERE tenant_id = ?
                          AND id = ?
                          AND purpose = 'BOOKING_CREATION'
                        """,
                MAPPER,
                tenantId,
                verificationId
        ).stream().findFirst();
    }

    @Override
    public Optional<Verification> findForUpdate(
            UUID tenantId,
            UUID verificationId
    ) {

        return jdbc.query(
                """
                        SELECT *
                        FROM public_customer_verifications
                        WHERE tenant_id = ?
                          AND id = ?
                          AND purpose = 'BOOKING_CREATION'
                        FOR UPDATE
                        """,
                MAPPER,
                tenantId,
                verificationId
        ).stream().findFirst();
    }

    @Override
    public boolean registerFailedAttempt(
            UUID tenantId,
            UUID verificationId,
            int maxAttempts
    ) {

        int updated = jdbc.update(
                """
                        UPDATE public_customer_verifications
                        SET attempts = attempts + 1
                        WHERE tenant_id = ?
                          AND id = ?
                          AND purpose = 'BOOKING_CREATION'
                          AND attempts < ?
                          AND expires_at > clock_timestamp()
                          AND verification_token_hash IS NULL
                          AND consumed_at IS NULL
                        """,
                tenantId,
                verificationId,
                maxAttempts
        );

        return updated == 1;
    }

    @Override
    public boolean markVerified(
            UUID tenantId,
            UUID verificationId,
            VerificationChannel channel,
            Instant verifiedAt,
            String tokenHash,
            Instant tokenExpiresAt
    ) {

        int updated = jdbc.update(
                """
                        UPDATE public_customer_verifications
                        SET
                            email_verified_at =
                                CASE
                                    WHEN verification_channel = 'EMAIL'
                                    THEN CAST(? AS TIMESTAMPTZ)
                                    ELSE NULL
                                END,
                        
                            sms_verified_at =
                                CASE
                                    WHEN verification_channel = 'SMS'
                                    THEN CAST(? AS TIMESTAMPTZ)
                                    ELSE NULL
                                END,
                        
                            verification_token_hash = ?,
                            token_expires_at = ?
                        
                        WHERE tenant_id = ?
                          AND id = ?
                          AND purpose = 'BOOKING_CREATION'
                          AND verification_channel = ?
                          AND expires_at > clock_timestamp()
                          AND attempts < 5
                          AND verification_token_hash IS NULL
                          AND consumed_at IS NULL
                        """,
                Timestamp.from(verifiedAt),
                Timestamp.from(verifiedAt),
                tokenHash,
                Timestamp.from(tokenExpiresAt),
                tenantId,
                verificationId,
                channel.name()
        );

        return updated == 1;
    }

    @Override
    public boolean consumeToken(
            UUID tenantId,
            String tokenHash,
            Instant now
    ) {

        int updated = jdbc.update(
                """
                        UPDATE public_customer_verifications
                        SET consumed_at = ?
                        WHERE tenant_id = ?
                          AND verification_token_hash = ?
                          AND purpose = 'BOOKING_CREATION'
                          AND consumed_at IS NULL
                          AND token_expires_at > clock_timestamp()
                          AND (
                              (
                                  verification_channel = 'EMAIL'
                                  AND email_verified_at IS NOT NULL
                              )
                              OR
                              (
                                  verification_channel = 'SMS'
                                  AND sms_verified_at IS NOT NULL
                              )
                          )
                        """,
                Timestamp.from(now),
                tenantId,
                tokenHash
        );

        return updated == 1;
    }

    @Override
    public boolean replaceCode(
            UUID tenantId,
            UUID verificationId,
            VerificationChannel channel,
            String newCodeHash,
            Instant newExpiresAt,
            Instant now,
            int maxResends,
            Instant resendAllowedBefore
    ) {

        int updated = jdbc.update(
                """
                        UPDATE public_customer_verifications
                        SET
                            email_code_hash =
                                CASE
                                    WHEN verification_channel = 'EMAIL'
                                    THEN ? ELSE NULL
                                END,
                        
                            sms_code_hash =
                                CASE
                                    WHEN verification_channel = 'SMS'
                                    THEN ? ELSE NULL
                                END,
                        
                            expires_at = ?,
                            last_sent_at = ?,
                            resend_count = resend_count + 1,
                            attempts = 0,
                            email_verified_at = NULL,
                            sms_verified_at = NULL,
                            verification_token_hash = NULL,
                            token_expires_at = NULL
                        
                        WHERE tenant_id = ?
                          AND id = ?
                          AND purpose = 'BOOKING_CREATION'
                          AND verification_channel = ?
                          AND resend_count < ?
                          AND last_sent_at <= ?
                          AND verification_token_hash IS NULL
                          AND consumed_at IS NULL
                        """,
                channel == VerificationChannel.EMAIL
                        ? newCodeHash : null,
                channel == VerificationChannel.SMS
                        ? newCodeHash : null,
                Timestamp.from(newExpiresAt),
                Timestamp.from(now),
                tenantId,
                verificationId,
                channel.name(),
                maxResends,
                Timestamp.from(resendAllowedBefore)
        );

        return updated == 1;
    }

    @Override
    public Optional<Verification> findByTokenHash(
            UUID tenantId,
            String tokenHash
    ) {

        return jdbc.query(
                """
                        SELECT *
                        FROM public_customer_verifications
                        WHERE tenant_id = ?
                          AND verification_token_hash = ?
                          AND purpose = 'BOOKING_CREATION'
                        """,
                MAPPER,
                tenantId,
                tokenHash
        ).stream().findFirst();
    }

    @Override
    public Optional<Verification> findByTokenHashForUpdate(
            UUID tenantId,
            String tokenHash
    ) {

        return jdbc.query(
                """
                        SELECT *
                        FROM public_customer_verifications
                        WHERE tenant_id = ?
                          AND verification_token_hash = ?
                          AND purpose = 'BOOKING_CREATION'
                        FOR UPDATE
                        """,
                MAPPER,
                tenantId,
                tokenHash
        ).stream().findFirst();
    }
}
