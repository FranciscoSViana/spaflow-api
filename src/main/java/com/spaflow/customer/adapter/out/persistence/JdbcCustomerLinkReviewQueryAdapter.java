package com.spaflow.customer.adapter.out.persistence;

import com.spaflow.customer.application.port.out.CustomerLinkReviewQueryPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcCustomerLinkReviewQueryAdapter
        implements CustomerLinkReviewQueryPort {

    private final JdbcTemplate jdbc;

    public JdbcCustomerLinkReviewQueryAdapter(
            JdbcTemplate jdbc
    ) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<UUID> findRequestOwner(
            UUID tenantId,
            UUID requestId
    ) {

        return jdbc.query(
                """
                        SELECT user_id
                          FROM customer_link_requests
                         WHERE tenant_id = ?
                           AND id = ?
                        """,
                (rs, rowNum) ->
                        rs.getObject("user_id", UUID.class),
                tenantId,
                requestId
        ).stream().findFirst();
    }
}
