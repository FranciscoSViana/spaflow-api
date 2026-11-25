package com.spaflow.customer.adapter.out.persistence;

import com.spaflow.customer.application.port.out.CustomerIdentityRepositoryPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Repository
public class JdbcCustomerIdentityRepository
        implements CustomerIdentityRepositoryPort {

    private final JdbcTemplate jdbc;

    public JdbcCustomerIdentityRepository(
            JdbcTemplate jdbc
    ) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<UUID> findByPhone(
            UUID tenantId,
            String phone
    ) {

        return jdbc.query(
                """
                        SELECT id
                        FROM customers
                        WHERE tenant_id = ?
                          AND phone = ?
                        """,
                (rs, rowNum) ->
                        rs.getObject("id", UUID.class),
                tenantId,
                phone
        ).stream().findFirst();
    }

    @Override
    public Set<UUID> findByEmail(
            UUID tenantId,
            String email
    ) {

        return Set.copyOf(
                jdbc.query(
                        """
                                SELECT id
                                FROM customers
                                WHERE tenant_id = ?
                                  AND LOWER(BTRIM(email)) = ?
                                """,
                        (rs, rowNum) ->
                                rs.getObject("id", UUID.class),
                        tenantId,
                        email
                )
        );
    }
}
