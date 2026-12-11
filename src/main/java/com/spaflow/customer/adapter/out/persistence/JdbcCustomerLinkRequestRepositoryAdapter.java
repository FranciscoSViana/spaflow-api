package com.spaflow.customer.adapter.out.persistence;

import com.spaflow.customer.application.port.out.CustomerLinkRequestRepositoryPort;
import com.spaflow.customer.domain.model.CustomerLinkRequest;
import com.spaflow.customer.domain.model.CustomerLinkRequestStatus;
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
public class JdbcCustomerLinkRequestRepositoryAdapter
        implements CustomerLinkRequestRepositoryPort {

    private static final String SELECT = """
            SELECT id,
                   user_id,
                   tenant_id,
                   status,
                   created_at,
                   expires_at,
                   reviewed_at,
                   reviewed_by_user_id,
                   authorization_id
              FROM customer_link_requests
            """;

    private static final RowMapper<CustomerLinkRequest> MAPPER =
            (rs, rowNum) -> new CustomerLinkRequest(
                    rs.getObject("id", UUID.class),
                    rs.getObject("user_id", UUID.class),
                    rs.getObject("tenant_id", UUID.class),
                    CustomerLinkRequestStatus.valueOf(
                            rs.getString("status")
                    ),
                    instant(rs, "created_at"),
                    instant(rs, "expires_at"),
                    instant(rs, "reviewed_at"),
                    rs.getObject(
                            "reviewed_by_user_id",
                            UUID.class
                    ),
                    rs.getObject(
                            "authorization_id",
                            UUID.class
                    )
            );

    private final JdbcTemplate jdbc;

    public JdbcCustomerLinkRequestRepositoryAdapter(
            JdbcTemplate jdbc
    ) {
        this.jdbc = jdbc;
    }

    @Override
    public void insert(CustomerLinkRequest request) {

        int affected = jdbc.update(
                """
                        INSERT INTO customer_link_requests
                        (
                            id,
                            user_id,
                            tenant_id,
                            status,
                            created_at,
                            expires_at
                        )
                        VALUES (?, ?, ?, 'PENDING', ?, ?)
                        """,
                request.id(),
                request.userId(),
                request.tenantId(),
                Timestamp.from(request.createdAt()),
                Timestamp.from(request.expiresAt())
        );

        if (affected != 1) {
            throw new IllegalStateException(
                    "Não foi possível registrar a solicitação."
            );
        }
    }

    @Override
    public Optional<CustomerLinkRequest> findPending(
            UUID userId,
            UUID tenantId,
            Instant now
    ) {

        return jdbc.query(
                SELECT + """
                         WHERE user_id = ?
                           AND tenant_id = ?
                           AND status = 'PENDING'
                           AND expires_at > ?
                        """,
                MAPPER,
                userId,
                tenantId,
                Timestamp.from(now)
        ).stream().findFirst();
    }

    @Override
    public Optional<CustomerLinkRequest> findForUpdate(
            UUID tenantId,
            UUID requestId
    ) {

        return jdbc.query(
                SELECT + """
                         WHERE tenant_id = ?
                           AND id = ?
                         FOR UPDATE
                        """,
                MAPPER,
                tenantId,
                requestId
        ).stream().findFirst();
    }

    @Override
    public Optional<CustomerLinkRequest> findOwned(
            UUID userId,
            UUID requestId
    ) {

        return jdbc.query(
                SELECT + """
                         WHERE user_id = ?
                           AND id = ?
                        """,
                MAPPER,
                userId,
                requestId
        ).stream().findFirst();
    }

    @Override
    public void expirePending(
            UUID userId,
            UUID tenantId,
            Instant now
    ) {

        jdbc.update(
                """
                        UPDATE customer_link_requests
                           SET status = 'EXPIRED'
                         WHERE user_id = ?
                           AND tenant_id = ?
                           AND status = 'PENDING'
                           AND expires_at <= ?
                        """,
                userId,
                tenantId,
                Timestamp.from(now)
        );
    }

    @Override
    public boolean approve(
            UUID tenantId,
            UUID requestId,
            UUID administratorId,
            UUID authorizationId,
            Instant now
    ) {

        return jdbc.update(
                """
                        UPDATE customer_link_requests r
                           SET status = 'APPROVED',
                               reviewed_at = ?,
                               reviewed_by_user_id = ?,
                               authorization_id = ?
                         WHERE r.tenant_id = ?
                           AND r.id = ?
                           AND r.status = 'PENDING'
                           AND r.created_at <= ?
                           AND r.expires_at > ?
                           AND EXISTS (
                               SELECT 1
                                 FROM customer_account_link_authorizations a
                                WHERE a.id = ?
                                  AND a.user_id = r.user_id
                                  AND a.tenant_id = r.tenant_id
                                  AND a.authorized_by_user_id = ?
                                  AND a.consumed_at IS NULL
                                  AND a.revoked_at IS NULL
                                  AND a.expires_at > ?
                           )
                        """,
                Timestamp.from(now),
                administratorId,
                authorizationId,
                tenantId,
                requestId,
                Timestamp.from(now),
                Timestamp.from(now),
                authorizationId,
                administratorId,
                Timestamp.from(now)
        ) == 1;
    }

    @Override
    public boolean reject(
            UUID tenantId,
            UUID requestId,
            UUID administratorId,
            Instant now
    ) {

        return jdbc.update(
                """
                        UPDATE customer_link_requests
                           SET status = 'REJECTED',
                               reviewed_at = ?,
                               reviewed_by_user_id = ?
                         WHERE tenant_id = ?
                           AND id = ?
                           AND status = 'PENDING'
                           AND created_at <= ?
                           AND expires_at > ?
                        """,
                Timestamp.from(now),
                administratorId,
                tenantId,
                requestId,
                Timestamp.from(now),
                Timestamp.from(now)
        ) == 1;
    }

    @Override
    public boolean cancel(
            UUID userId,
            UUID requestId
    ) {

        return jdbc.update(
                """
                        UPDATE customer_link_requests
                           SET status = 'CANCELLED'
                         WHERE user_id = ?
                           AND id = ?
                           AND status = 'PENDING'
                        """,
                userId,
                requestId
        ) == 1;
    }

    private static Instant instant(
            ResultSet rs,
            String column
    ) throws SQLException {

        Timestamp timestamp = rs.getTimestamp(column);

        return timestamp == null
                ? null
                : timestamp.toInstant();
    }
}
