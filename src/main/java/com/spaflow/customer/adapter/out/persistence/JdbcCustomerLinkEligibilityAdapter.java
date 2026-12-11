package com.spaflow.customer.adapter.out.persistence;

import com.spaflow.customer.application.port.out.CustomerLinkEligibilityPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class JdbcCustomerLinkEligibilityAdapter
        implements CustomerLinkEligibilityPort {

    private final JdbcTemplate jdbcTemplate;

    public JdbcCustomerLinkEligibilityAdapter(
            JdbcTemplate jdbcTemplate
    ) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public boolean lockActiveAccount(UUID userId) {

        boolean activeAccount = !jdbcTemplate.query(
                """
                        SELECT user_id
                          FROM customer_accounts
                         WHERE user_id = ?
                           AND status = 'ACTIVE'
                         FOR UPDATE
                        """,
                (rs, rowNum) ->
                        rs.getObject("user_id", UUID.class),
                userId
        ).isEmpty();

        if (!activeAccount) {
            return false;
        }

        return !jdbcTemplate.query(
                """
                        SELECT id
                          FROM users
                         WHERE id = ?
                           AND status = 'ACTIVE'
                           AND email_verified_at IS NOT NULL
                         FOR UPDATE
                        """,
                (rs, rowNum) ->
                        rs.getObject("id", UUID.class),
                userId
        ).isEmpty();
    }

    @Override
    public boolean lockEligibleCustomer(
            UUID tenantId,
            UUID customerId
    ) {

        return !jdbcTemplate.query(
                """
                        SELECT c.id
                          FROM customers c
                          JOIN tenants t
                            ON t.id = c.tenant_id
                         WHERE c.tenant_id = ?
                           AND c.id = ?
                           AND t.status IN ('ACTIVE', 'TRIAL')
                         FOR UPDATE OF c
                        """,
                (rs, rowNum) ->
                        rs.getObject("id", UUID.class),
                tenantId,
                customerId
        ).isEmpty();
    }
}
