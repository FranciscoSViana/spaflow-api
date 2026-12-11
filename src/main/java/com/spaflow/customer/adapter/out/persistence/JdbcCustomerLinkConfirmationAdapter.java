package com.spaflow.customer.adapter.out.persistence;

import com.spaflow.customer.application.port.out.CustomerLinkConfirmationPort;
import com.spaflow.customer.domain.model.CustomerAccountLinkAuthorization;
import com.spaflow.customer.domain.model.CustomerAccountLinkProof;
import org.springframework.jdbc.core.JdbcTemplate;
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
public class JdbcCustomerLinkConfirmationAdapter
        implements CustomerLinkConfirmationPort {

    private final JdbcTemplate jdbc;

    public JdbcCustomerLinkConfirmationAdapter(
            JdbcTemplate jdbc
    ) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<CustomerAccountLinkAuthorization> lockAuthorization(
            UUID userId,
            UUID requestId
    ) {

        return jdbc.query(
                """
                        SELECT a.id,
                               a.user_id,
                               a.tenant_id,
                               a.customer_id,
                               a.token_hash,
                               a.proof_type,
                               a.created_at,
                               a.expires_at,
                               a.consumed_at,
                               a.revoked_at
                          FROM customer_link_requests r
                          JOIN customer_account_link_authorizations a
                            ON a.id = r.authorization_id
                           AND a.user_id = r.user_id
                           AND a.tenant_id = r.tenant_id
                         WHERE r.id = ?
                           AND r.user_id = ?
                           AND r.status = 'APPROVED'
                           AND r.confirmed_at IS NULL
                           AND a.proof_type = 'AUTHORIZED_REVIEW'
                           AND a.authorized_by_user_id =
                               r.reviewed_by_user_id
                         FOR UPDATE OF r, a
                        """,
                (rs, rowNum) ->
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
                        ),
                requestId,
                userId
        ).stream().findFirst();
    }

    @Override
    public boolean confirm(
            UUID userId,
            UUID requestId,
            UUID authorizationId,
            Instant now
    ) {

        return jdbc.update(
                """
                        UPDATE customer_link_requests r
                           SET confirmed_at = ?
                         WHERE r.id = ?
                           AND r.user_id = ?
                           AND r.authorization_id = ?
                           AND r.status = 'APPROVED'
                           AND r.confirmed_at IS NULL
                           AND EXISTS (
                               SELECT 1
                                 FROM customer_account_link_authorizations a
                                 JOIN customer_account_links l
                                   ON l.user_id = a.user_id
                                  AND l.tenant_id = a.tenant_id
                                  AND l.customer_id = a.customer_id
                                WHERE a.id = r.authorization_id
                                  AND a.user_id = r.user_id
                                  AND a.tenant_id = r.tenant_id
                                  AND a.consumed_at IS NOT NULL
                                  AND a.revoked_at IS NULL
                           )
                        """,
                Timestamp.from(now),
                requestId,
                userId,
                authorizationId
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
}
