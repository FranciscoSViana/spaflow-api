package com.spaflow.booking.adapter.out.persistence;

import com.spaflow.booking.application.port.out.PublicBookingAccessVerificationRepositoryPort;
import com.spaflow.booking.application.port.out.PublicBookingVerifiedContactRepositoryPort.VerifiedContact;
import com.spaflow.booking.domain.model.PublicBookingAccessVerification;
import com.spaflow.customer.domain.model.VerificationChannel;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class JdbcPublicBookingAccessVerificationRepositoryAdapter implements PublicBookingAccessVerificationRepositoryPort {

    private final JdbcTemplate jdbc;

    private static final String SELECT = """
            SELECT
                id,
                tenant_id,
                booking_id,
                verification_channel,
                CASE
                    WHEN verification_channel = 'EMAIL'
                        THEN email_code_hash
                    ELSE sms_code_hash
                END AS code_hash,
                attempts,
                resend_count,
                created_at,
                expires_at,
                last_sent_at,
                CASE
                    WHEN verification_channel = 'EMAIL'
                        THEN email_verified_at
                    ELSE sms_verified_at
                END AS verified_at,
                consumed_at
            FROM public_customer_verifications
            WHERE tenant_id = ?
              AND booking_id = ?
              AND id = ?
              AND purpose = 'BOOKING_MANAGEMENT'
            """;

    private static final RowMapper<PublicBookingAccessVerification>
            ROW_MAPPER = (rs, rowNum) ->
            new PublicBookingAccessVerification(
                    rs.getObject("id", UUID.class),
                    rs.getObject("tenant_id", UUID.class),
                    rs.getObject("booking_id", UUID.class),
                    VerificationChannel.valueOf(
                            rs.getString("verification_channel")
                    ),
                    rs.getString("code_hash"),
                    rs.getInt("attempts"),
                    rs.getInt("resend_count"),
                    toInstant(rs.getTimestamp("created_at")),
                    toInstant(rs.getTimestamp("expires_at")),
                    toInstant(rs.getTimestamp("last_sent_at")),
                    toInstant(rs.getTimestamp("verified_at")),
                    toInstant(rs.getTimestamp("consumed_at"))
            );

    public JdbcPublicBookingAccessVerificationRepositoryAdapter(
            JdbcTemplate jdbc
    ) {
        this.jdbc = jdbc;
    }

    @Override
    public void create(
            UUID verificationId,
            VerifiedContact contact,
            String codeHash,
            Instant now,
            Instant expiresAt
    ) {

        Objects.requireNonNull(verificationId);
        Objects.requireNonNull(contact);
        Objects.requireNonNull(now);
        Objects.requireNonNull(expiresAt);

        validateHash(codeHash);

        if (!expiresAt.isAfter(now)) {
            throw new IllegalArgumentException(
                    "Expiração inválida."
            );
        }

        // O contato é recuperado novamente da origem pública.
        // Não confiamos nos dados pessoais recebidos no argumento.
        String sql = """
                INSERT INTO public_customer_verifications (
                    id,
                    tenant_id,
                    booking_id,
                    purpose,
                    full_name,
                    email,
                    phone,
                    verification_channel,
                    email_code_hash,
                    sms_code_hash,
                    attempts,
                    resend_count,
                    created_at,
                    expires_at,
                    last_sent_at
                )
                SELECT
                    ?,
                    p.tenant_id,
                    p.booking_id,
                    'BOOKING_MANAGEMENT',
                    v.full_name,
                    v.email,
                    v.phone,
                    v.verification_channel,
                    CASE
                        WHEN v.verification_channel = 'EMAIL'
                            THEN CAST(? AS VARCHAR)
                        ELSE NULL
                    END,
                    CASE
                        WHEN v.verification_channel = 'SMS'
                            THEN CAST(? AS VARCHAR)
                        ELSE NULL
                    END,
                    0,
                    0,
                    ?,
                    ?,
                    ?
                FROM public_booking_idempotency p
                INNER JOIN public_customer_verifications v
                    ON v.tenant_id = p.tenant_id
                    AND v.id = p.verification_id
                WHERE p.tenant_id = ?
                  AND p.booking_id = ?
                  AND v.id = ?
                  AND v.purpose = 'BOOKING_CREATION'
                  AND v.verification_channel = ?
                  AND v.consumed_at IS NOT NULL
                  AND v.verification_token_hash IS NOT NULL
                  AND (
                      (
                          v.verification_channel = 'EMAIL'
                          AND v.email_verified_at IS NOT NULL
                      )
                      OR
                      (
                          v.verification_channel = 'SMS'
                          AND v.sms_verified_at IS NOT NULL
                      )
                  )
                """;

        int affected = jdbc.update(
                sql,
                verificationId,
                codeHash,
                codeHash,
                Timestamp.from(now),
                Timestamp.from(expiresAt),
                Timestamp.from(now),
                contact.tenantId(),
                contact.bookingId(),
                contact.originalVerificationId(),
                contact.channel().name()
        );

        if (affected != 1) {
            throw new IllegalStateException(
                    "Não foi possível criar a verificação."
            );
        }
    }

    @Override
    public Optional<PublicBookingAccessVerification> find(
            UUID tenantId,
            UUID bookingId,
            UUID verificationId
    ) {

        return jdbc.query(
                SELECT,
                ROW_MAPPER,
                tenantId,
                bookingId,
                verificationId
        ).stream().findFirst();
    }

    @Override
    public Optional<PublicBookingAccessVerification> findForUpdate(
            UUID tenantId,
            UUID bookingId,
            UUID verificationId
    ) {

        return jdbc.query(
                SELECT + " FOR UPDATE",
                ROW_MAPPER,
                tenantId,
                bookingId,
                verificationId
        ).stream().findFirst();
    }

    @Override
    public boolean registerFailedAttempt(
            UUID tenantId,
            UUID bookingId,
            UUID verificationId,
            Instant now
    ) {

        String sql = """
                UPDATE public_customer_verifications
                SET attempts = attempts + 1
                WHERE tenant_id = ?
                  AND booking_id = ?
                  AND id = ?
                  AND purpose = 'BOOKING_MANAGEMENT'
                  AND attempts < 5
                  AND consumed_at IS NULL
                  AND email_verified_at IS NULL
                  AND sms_verified_at IS NULL
                  AND created_at <= ?
                  AND expires_at > ?
                """;

        return jdbc.update(
                sql,
                tenantId,
                bookingId,
                verificationId,
                Timestamp.from(now),
                Timestamp.from(now)
        ) == 1;
    }

    @Override
    public boolean markVerifiedAndConsumed(
            UUID tenantId,
            UUID bookingId,
            UUID verificationId,
            Instant now
    ) {

        String sql = """
                UPDATE public_customer_verifications
                SET
                    email_verified_at = CASE
                        WHEN verification_channel = 'EMAIL'
                            THEN CAST(? AS TIMESTAMPTZ)
                        ELSE NULL
                    END,
                    sms_verified_at = CASE
                        WHEN verification_channel = 'SMS'
                            THEN CAST(? AS TIMESTAMPTZ)
                        ELSE NULL
                    END,
                    consumed_at = ?
                WHERE tenant_id = ?
                  AND booking_id = ?
                  AND id = ?
                  AND purpose = 'BOOKING_MANAGEMENT'
                  AND consumed_at IS NULL
                  AND email_verified_at IS NULL
                  AND sms_verified_at IS NULL
                  AND attempts < 5
                  AND created_at <= ?
                  AND expires_at > ?
                  AND verification_token_hash IS NULL
                  AND token_expires_at IS NULL
                """;

        Timestamp timestamp = Timestamp.from(now);

        return jdbc.update(
                sql,
                timestamp,
                timestamp,
                timestamp,
                tenantId,
                bookingId,
                verificationId,
                timestamp,
                timestamp
        ) == 1;
    }

    @Override
    public boolean replaceCode(
            UUID tenantId,
            UUID bookingId,
            UUID verificationId,
            String newCodeHash,
            Instant newExpiresAt,
            Instant now,
            Instant resendAllowedBefore
    ) {

        validateHash(newCodeHash);

        if (!newExpiresAt.isAfter(now)) {
            throw new IllegalArgumentException(
                    "Expiração inválida."
            );
        }

        if (resendAllowedBefore.isAfter(now)) {
            throw new IllegalArgumentException(
                    "Intervalo de reenvio inválido."
            );
        }

        String sql = """
                UPDATE public_customer_verifications
                SET
                    email_code_hash = CASE
                        WHEN verification_channel = 'EMAIL'
                            THEN CAST(? AS VARCHAR)
                        ELSE NULL
                    END,
                    sms_code_hash = CASE
                        WHEN verification_channel = 'SMS'
                            THEN CAST(? AS VARCHAR)
                        ELSE NULL
                    END,
                    attempts = 0,
                    resend_count = resend_count + 1,
                    expires_at = ?,
                    last_sent_at = ?
                WHERE tenant_id = ?
                  AND booking_id = ?
                  AND id = ?
                  AND purpose = 'BOOKING_MANAGEMENT'
                  AND consumed_at IS NULL
                  AND email_verified_at IS NULL
                  AND sms_verified_at IS NULL
                  AND resend_count < 3
                  AND created_at <= ?
                  AND last_sent_at <= ?
                  AND CASE
                      WHEN verification_channel = 'EMAIL'
                          THEN email_code_hash
                      ELSE sms_code_hash
                  END <> ?
                """;

        return jdbc.update(
                sql,
                newCodeHash,
                newCodeHash,
                Timestamp.from(newExpiresAt),
                Timestamp.from(now),
                tenantId,
                bookingId,
                verificationId,
                Timestamp.from(now),
                Timestamp.from(resendAllowedBefore),
                newCodeHash
        ) == 1;
    }

    private static Instant toInstant(Timestamp timestamp) {

        return timestamp == null
                ? null
                : timestamp.toInstant();
    }

    private static void validateHash(String hash) {

        if (hash == null
                || !hash.matches("^[a-f0-9]{64}$")) {

            throw new IllegalArgumentException(
                    "Hash do código inválido."
            );
        }
    }
}
