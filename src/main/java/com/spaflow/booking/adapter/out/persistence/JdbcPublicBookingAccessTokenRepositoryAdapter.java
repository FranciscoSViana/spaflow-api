package com.spaflow.booking.adapter.out.persistence;

import com.spaflow.booking.application.port.out.PublicBookingAccessTokenRepositoryPort;
import com.spaflow.booking.domain.model.PublicBookingAccessToken;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class JdbcPublicBookingAccessTokenRepositoryAdapter implements PublicBookingAccessTokenRepositoryPort {

    private final JdbcTemplate jdbc;

    public JdbcPublicBookingAccessTokenRepositoryAdapter(
            JdbcTemplate jdbc
    ) {
        this.jdbc = jdbc;
    }

    private static final RowMapper<PublicBookingAccessToken> MAPPER =
            (rs, rowNum) -> {

                Timestamp revokedAt =
                        rs.getTimestamp("revoked_at");

                return new PublicBookingAccessToken(
                        rs.getObject("id", UUID.class),
                        rs.getObject("tenant_id", UUID.class),
                        rs.getObject("booking_id", UUID.class),
                        rs.getString("token_hash"),
                        rs.getTimestamp("created_at").toInstant(),
                        rs.getTimestamp("expires_at").toInstant(),
                        revokedAt == null
                                ? null
                                : revokedAt.toInstant()
                );
            };

    @Override
    public void save(PublicBookingAccessToken token) {

        int inserted = jdbc.update(
                """
                        INSERT INTO public_booking_access_tokens (
                            id,
                            tenant_id,
                            booking_id,
                            token_hash,
                            created_at,
                            expires_at,
                            revoked_at
                        )
                        VALUES (?, ?, ?, ?, ?, ?, ?)
                        """,
                token.id(),
                token.tenantId(),
                token.bookingId(),
                token.tokenHash(),
                Timestamp.from(token.createdAt()),
                Timestamp.from(token.expiresAt()),
                token.revokedAt() == null
                        ? null
                        : Timestamp.from(token.revokedAt())
        );

        if (inserted != 1) {

            throw new IllegalStateException(
                    "Não foi possível persistir a credencial."
            );
        }
    }

    @Override
    public Optional<PublicBookingAccessToken> find(
            UUID tenantId,
            UUID bookingId,
            String tokenHash
    ) {

        return jdbc.query(
                """
                        SELECT
                            id,
                            tenant_id,
                            booking_id,
                            token_hash,
                            created_at,
                            expires_at,
                            revoked_at
                        FROM public_booking_access_tokens
                        WHERE tenant_id = ?
                          AND booking_id = ?
                          AND token_hash = ?
                        """,
                MAPPER,
                tenantId,
                bookingId,
                tokenHash
        ).stream().findFirst();
    }

    @Override
    public boolean revoke(
            UUID tenantId,
            UUID bookingId,
            UUID tokenId,
            Instant revokedAt
    ) {

        return jdbc.update(
                """
                        UPDATE public_booking_access_tokens
                        SET revoked_at = ?
                        WHERE tenant_id = ?
                          AND booking_id = ?
                          AND id = ?
                          AND revoked_at IS NULL
                        """,
                Timestamp.from(revokedAt),
                tenantId,
                bookingId,
                tokenId
        ) == 1;
    }

    @Override
    public int revokeAll(
            UUID tenantId,
            UUID bookingId,
            Instant revokedAt
    ) {

        return jdbc.update(
                """
                        UPDATE public_booking_access_tokens
                        SET revoked_at = ?
                        WHERE tenant_id = ?
                          AND booking_id = ?
                          AND revoked_at IS NULL
                        """,
                Timestamp.from(revokedAt),
                tenantId,
                bookingId
        );
    }

    @Override
    public Optional<PublicBookingAccessToken> findForUpdate(
            UUID tenantId,
            UUID bookingId,
            String tokenHash
    ) {

        return jdbc.query(
                """
                        SELECT
                            id,
                            tenant_id,
                            booking_id,
                            token_hash,
                            created_at,
                            expires_at,
                            revoked_at
                        FROM public_booking_access_tokens
                        WHERE tenant_id = ?
                          AND booking_id = ?
                          AND token_hash = ?
                        FOR UPDATE
                        """,
                MAPPER,
                tenantId,
                bookingId,
                tokenHash
        ).stream().findFirst();
    }
}
