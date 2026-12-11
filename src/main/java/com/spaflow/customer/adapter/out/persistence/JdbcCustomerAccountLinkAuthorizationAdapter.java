package com.spaflow.customer.adapter.out.persistence;

import com.spaflow.customer.application.port.out.CustomerAccountLinkAuthorizationPort;
import com.spaflow.customer.domain.model.CustomerAccountLinkAuthorization;
import com.spaflow.customer.domain.model.CustomerAccountLinkProof;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class JdbcCustomerAccountLinkAuthorizationAdapter
        implements CustomerAccountLinkAuthorizationPort {

    private static final RowMapper<CustomerAccountLinkAuthorization>
            ROW_MAPPER = (rs, rowNum) ->
            new CustomerAccountLinkAuthorization(
                    rs.getObject("id", UUID.class),
                    rs.getObject("user_id", UUID.class),
                    rs.getObject("tenant_id", UUID.class),
                    rs.getObject("customer_id", UUID.class),
                    rs.getString("token_hash"),
                    CustomerAccountLinkProof.valueOf(
                            rs.getString("proof_type")
                    ),
                    instant(rs, "created_at"),
                    instant(rs, "expires_at"),
                    instant(rs, "consumed_at"),
                    instant(rs, "revoked_at")
            );

    private final JdbcTemplate jdbcTemplate;

    public JdbcCustomerAccountLinkAuthorizationAdapter(
            JdbcTemplate jdbcTemplate
    ) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void save(
            CustomerAccountLinkAuthorization authorization
    ) {

        jdbcTemplate.update(
                """
                        INSERT INTO customer_account_link_authorizations
                        (
                            id,
                            user_id,
                            tenant_id,
                            customer_id,
                            token_hash,
                            proof_type,
                            created_at,
                            expires_at,
                            consumed_at,
                            revoked_at
                        )
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                authorization.id(),
                authorization.userId(),
                authorization.tenantId(),
                authorization.customerId(),
                authorization.tokenHash(),
                authorization.proofType().name(),
                timestamp(authorization.createdAt()),
                timestamp(authorization.expiresAt()),
                timestamp(authorization.consumedAt()),
                timestamp(authorization.revokedAt())
        );
    }

    @Override
    public Optional<CustomerAccountLinkAuthorization> findForUpdate(
            UUID userId,
            String tokenHash
    ) {

        return jdbcTemplate.query(
                """
                        SELECT id,
                               user_id,
                               tenant_id,
                               customer_id,
                               token_hash,
                               proof_type,
                               created_at,
                               expires_at,
                               consumed_at,
                               revoked_at
                          FROM customer_account_link_authorizations
                         WHERE user_id = ?
                           AND token_hash = ?
                           FOR UPDATE
                        """,
                ROW_MAPPER,
                userId,
                tokenHash
        ).stream().findFirst();
    }

    @Override
    public void revokeOutstanding(
            UUID userId,
            UUID tenantId,
            Instant now
    ) {

        jdbcTemplate.update(
                """
                        UPDATE customer_account_link_authorizations
                           SET revoked_at = ?
                         WHERE user_id = ?
                           AND tenant_id = ?
                           AND consumed_at IS NULL
                           AND revoked_at IS NULL
                        """,
                Timestamp.from(now),
                userId,
                tenantId
        );
    }

    @Override
    public boolean consume(
            UUID authorizationId,
            UUID userId,
            Instant now
    ) {

        return jdbcTemplate.update(
                """
                        UPDATE customer_account_link_authorizations
                           SET consumed_at = ?
                         WHERE id = ?
                           AND user_id = ?
                           AND consumed_at IS NULL
                           AND revoked_at IS NULL
                           AND created_at <= ?
                           AND expires_at > ?
                        """,
                Timestamp.from(now),
                authorizationId,
                userId,
                Timestamp.from(now),
                Timestamp.from(now)
        ) == 1;
    }

    private static Instant instant(
            ResultSet rs,
            String column
    ) throws SQLException {

        Timestamp value = rs.getTimestamp(column);

        return value == null
                ? null
                : value.toInstant();
    }

    private static Timestamp timestamp(Instant value) {

        return value == null
                ? null
                : Timestamp.from(value);
    }
}
