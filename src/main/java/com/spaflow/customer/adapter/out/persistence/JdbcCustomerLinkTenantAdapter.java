package com.spaflow.customer.adapter.out.persistence;

import com.spaflow.customer.application.port.out.CustomerLinkTenantPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcCustomerLinkTenantAdapter
        implements CustomerLinkTenantPort {

    private final JdbcTemplate jdbc;

    public JdbcCustomerLinkTenantAdapter(
            JdbcTemplate jdbc
    ) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<UUID> findEligibleTenantBySlug(
            String slug
    ) {

        return jdbc.query(
                """
                        SELECT id
                          FROM tenants
                         WHERE slug = ?
                           AND status IN ('ACTIVE', 'TRIAL')
                        """,
                (rs, rowNum) ->
                        rs.getObject("id", UUID.class),
                slug
        ).stream().findFirst();
    }
}
