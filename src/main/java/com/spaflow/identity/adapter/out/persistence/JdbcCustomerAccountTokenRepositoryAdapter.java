package com.spaflow.identity.adapter.out.persistence;

import com.spaflow.identity.application.port.out.CustomerAccountTokenRepositoryPort;
import com.spaflow.identity.domain.model.CustomerAccountToken;
import com.spaflow.identity.domain.model.CustomerAccountTokenPurpose;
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
public class JdbcCustomerAccountTokenRepositoryAdapter
        implements CustomerAccountTokenRepositoryPort {

    private static final String SELECT = """
            SELECT
                id,
                user_id,
                purpose,
                token_hash,
                credential_fingerprint,
                created_at,
                expires_at,
                consumed_at,
                revoked_at
            FROM customer_account_tokens
            WHERE token_hash = ?
            """;

    private static final RowMapper<CustomerAccountToken> MAPPER =
            (rs, rowNum) -> new CustomerAccountToken(
                    rs.getObject("id", UUID.class),
                    rs.getObject("user_id", UUID.class),
                    CustomerAccountTokenPurpose.valueOf(
                            rs.getString("purpose")
                    ),
                    rs.getString("token_hash"),
                    rs.getString("credential_fingerprint"),
                    instant(rs.getTimestamp("created_at")),
                    instant(rs.getTimestamp("expires_at")),
                    instant(rs.getTimestamp("consumed_at")),
                    instant(rs.getTimestamp("revoked_at"))
            );

    private final JdbcTemplate jdbc;

    public JdbcCustomerAccountTokenRepositoryAdapter(
            JdbcTemplate jdbc
    ) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void save(CustomerAccountToken token) {

        jdbc.update(
                """
                        INSERT INTO customer_account_tokens (
                            id,
                            user_id,
                            purpose,
                            token_hash,
                            credential_fingerprint,
                            created_at,
                            expires_at,
                            consumed_at,
                            revoked_at
                        )
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                token.id(),
                token.userId(),
                token.purpose().name(),
                token.tokenHash(),
                token.credentialFingerprint(),
                timestamp(token.createdAt()),
                timestamp(token.expiresAt()),
                timestamp(token.consumedAt()),
                timestamp(token.revokedAt())
        );
    }

    @Override
    public Optional<CustomerAccountToken> findByTokenHash(
            String tokenHash
    ) {

        return jdbc.query(
                        SELECT,
                        MAPPER,
                        tokenHash
                )
                .stream()
                .findFirst();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<CustomerAccountToken> findByTokenHashForUpdate(
            String tokenHash
    ) {

        return jdbc.query(
                        SELECT + " FOR UPDATE",
                        MAPPER,
                        tokenHash
                )
                .stream()
                .findFirst();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void revokeOutstanding(
            UUID userId,
            CustomerAccountTokenPurpose purpose,
            Instant now
    ) {

        jdbc.update(
                """
                        UPDATE customer_account_tokens
                        SET revoked_at = ?
                        WHERE user_id = ?
                          AND purpose = ?
                          AND consumed_at IS NULL
                          AND revoked_at IS NULL
                        """,
                timestamp(now),
                userId,
                purpose.name()
        );
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean consume(
            UUID tokenId,
            Instant now
    ) {

        return jdbc.update(
                """
                        UPDATE customer_account_tokens
                        SET consumed_at = ?
                        WHERE id = ?
                          AND consumed_at IS NULL
                          AND revoked_at IS NULL
                          AND created_at <= ?
                          AND expires_at > ?
                        """,
                timestamp(now),
                tokenId,
                timestamp(now),
                timestamp(now)
        ) == 1;
    }

    private static Timestamp timestamp(Instant instant) {

        return instant == null
                ? null
                : Timestamp.from(instant);
    }

    private static Instant instant(Timestamp timestamp) {

        return timestamp == null
                ? null
                : timestamp.toInstant();
    }
}
