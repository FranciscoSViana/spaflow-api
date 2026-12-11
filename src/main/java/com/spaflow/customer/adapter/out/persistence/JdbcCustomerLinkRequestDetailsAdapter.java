package com.spaflow.customer.adapter.out.persistence;

import com.spaflow.customer.application.dto.CustomerLinkRequestDetails;
import com.spaflow.customer.application.port.out.CustomerLinkRequestDetailsPort;
import com.spaflow.customer.domain.model.CustomerLinkRequestStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcCustomerLinkRequestDetailsAdapter
        implements CustomerLinkRequestDetailsPort {

    private final JdbcTemplate jdbc;

    public JdbcCustomerLinkRequestDetailsAdapter(
            JdbcTemplate jdbc
    ) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<CustomerLinkRequestDetails> findOwned(
            UUID userId,
            UUID requestId
    ) {

        return jdbc.query(
                """
                        SELECT r.id,
                               r.tenant_id,
                               r.status,
                               r.created_at,
                               r.expires_at,
                               r.reviewed_at,
                               r.confirmed_at,
                               a.expires_at AS authorization_expires_at,
                               a.consumed_at AS authorization_consumed_at,
                               a.revoked_at AS authorization_revoked_at,
                               EXISTS (
                                   SELECT 1
                                     FROM customer_account_links l
                                    WHERE l.user_id = r.user_id
                                      AND l.tenant_id = r.tenant_id
                                      AND l.customer_id = a.customer_id
                               ) AS linked
                          FROM customer_link_requests r
                          JOIN customer_accounts ca
                            ON ca.user_id = r.user_id
                          JOIN users u
                            ON u.id = r.user_id
                          LEFT JOIN customer_account_link_authorizations a
                            ON a.id = r.authorization_id
                           AND a.user_id = r.user_id
                           AND a.tenant_id = r.tenant_id
                         WHERE r.user_id = ?
                           AND r.id = ?
                           AND ca.status = 'ACTIVE'
                           AND u.status = 'ACTIVE'
                           AND u.email_verified_at IS NOT NULL
                        """,
                (rs, rowNum) ->
                        new CustomerLinkRequestDetails(
                                rs.getObject("id", UUID.class),
                                rs.getObject(
                                        "tenant_id",
                                        UUID.class
                                ),
                                CustomerLinkRequestStatus.valueOf(
                                        rs.getString("status")
                                ),
                                instant(rs, "created_at"),
                                instant(rs, "expires_at"),
                                instant(rs, "reviewed_at"),
                                instant(rs, "confirmed_at"),
                                instant(
                                        rs,
                                        "authorization_expires_at"
                                ),
                                instant(
                                        rs,
                                        "authorization_consumed_at"
                                ),
                                instant(
                                        rs,
                                        "authorization_revoked_at"
                                ),
                                rs.getBoolean("linked")
                        ),
                userId,
                requestId
        ).stream().findFirst();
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
