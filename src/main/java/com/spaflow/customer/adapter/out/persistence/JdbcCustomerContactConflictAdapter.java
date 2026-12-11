package com.spaflow.customer.adapter.out.persistence;

import com.spaflow.customer.application.port.out.CustomerContactConflictPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
public class JdbcCustomerContactConflictAdapter
        implements CustomerContactConflictPort {

    private final JdbcTemplate jdbc;

    public JdbcCustomerContactConflictAdapter(
            JdbcTemplate jdbc
    ) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean existsByContact(
            UUID tenantId,
            String email,
            String phone
    ) {

        Boolean exists = jdbc.queryForObject(
                """
                        SELECT EXISTS (
                            SELECT 1
                              FROM customers c
                             WHERE c.tenant_id = ?
                               AND (
                                   LOWER(TRIM(c.email)) =
                                       LOWER(TRIM(?))
                                   OR
                                   REGEXP_REPLACE(
                                       c.phone,
                                       '[^0-9]',
                                       '',
                                       'g'
                                   ) =
                                   REGEXP_REPLACE(
                                       ?,
                                       '[^0-9]',
                                       '',
                                       'g'
                                   )
                               )
                        )
                        """,
                Boolean.class,
                tenantId,
                email,
                phone
        );

        return Boolean.TRUE.equals(exists);
    }
}
