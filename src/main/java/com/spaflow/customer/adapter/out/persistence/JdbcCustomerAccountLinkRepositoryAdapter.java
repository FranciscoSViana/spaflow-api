package com.spaflow.customer.adapter.out.persistence;

import com.spaflow.customer.application.port.out.CustomerAccountLinkRepositoryPort;
import com.spaflow.customer.domain.model.CustomerAccountLink;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcCustomerAccountLinkRepositoryAdapter
        implements CustomerAccountLinkRepositoryPort {

    private static final String INSERT_SQL = """
            INSERT INTO customer_account_links
            (
                id,
                user_id,
                tenant_id,
                customer_id,
                linked_at
            )
            VALUES (?, ?, ?, ?, ?)
            """;

    private static final RowMapper<CustomerAccountLink> ROW_MAPPER =
            (rs, rowNum) -> new CustomerAccountLink(
                    rs.getObject("id", UUID.class),
                    rs.getObject("user_id", UUID.class),
                    rs.getObject("tenant_id", UUID.class),
                    rs.getObject("customer_id", UUID.class),
                    rs.getTimestamp("linked_at").toInstant()
            );

    private final JdbcTemplate jdbcTemplate;

    public JdbcCustomerAccountLinkRepositoryAdapter(
            JdbcTemplate jdbcTemplate
    ) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public Optional<CustomerAccountLink> findByUserIdAndTenantId(
            UUID userId,
            UUID tenantId
    ) {

        return jdbcTemplate.query(
                """
                        SELECT id,
                               user_id,
                               tenant_id,
                               customer_id,
                               linked_at
                          FROM customer_account_links
                         WHERE user_id = ?
                           AND tenant_id = ?
                        """,
                ROW_MAPPER,
                userId,
                tenantId
        ).stream().findFirst();
    }

    @Override
    public Optional<CustomerAccountLink> findByTenantIdAndCustomerId(
            UUID tenantId,
            UUID customerId
    ) {

        return jdbcTemplate.query(
                """
                        SELECT id,
                               user_id,
                               tenant_id,
                               customer_id,
                               linked_at
                          FROM customer_account_links
                         WHERE tenant_id = ?
                           AND customer_id = ?
                        """,
                ROW_MAPPER,
                tenantId,
                customerId
        ).stream().findFirst();
    }

    @Override
    public void save(CustomerAccountLink link) {

        jdbcTemplate.update(
                INSERT_SQL,
                link.id(),
                link.userId(),
                link.tenantId(),
                link.customerId(),
                Timestamp.from(link.linkedAt())
        );
    }

    @Override
    public boolean insertIfAbsent(
            CustomerAccountLink link
    ) {

        return jdbcTemplate.update(
                INSERT_SQL + " ON CONFLICT DO NOTHING",
                link.id(),
                link.userId(),
                link.tenantId(),
                link.customerId(),
                Timestamp.from(link.linkedAt())
        ) == 1;
    }
}
