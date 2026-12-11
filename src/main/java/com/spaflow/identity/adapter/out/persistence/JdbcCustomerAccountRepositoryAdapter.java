package com.spaflow.identity.adapter.out.persistence;

import com.spaflow.identity.application.port.out.CustomerAccountRepositoryPort;
import com.spaflow.identity.domain.model.CustomerAccount;
import com.spaflow.identity.domain.model.CustomerAccountStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcCustomerAccountRepositoryAdapter
        implements CustomerAccountRepositoryPort {

    private static final String SELECT = """
            SELECT
                user_id,
                status,
                created_at,
                updated_at
            FROM customer_accounts
            WHERE user_id = ?
            """;

    private static final RowMapper<CustomerAccount> MAPPER =
            (rs, rowNum) -> new CustomerAccount(
                    rs.getObject("user_id", UUID.class),
                    CustomerAccountStatus.valueOf(
                            rs.getString("status")
                    ),
                    rs.getTimestamp("created_at").toInstant(),
                    rs.getTimestamp("updated_at").toInstant()
            );

    private final JdbcTemplate jdbc;

    public JdbcCustomerAccountRepositoryAdapter(
            JdbcTemplate jdbc
    ) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void save(CustomerAccount account) {

        jdbc.update(
                """
                        INSERT INTO customer_accounts (
                            user_id,
                            status,
                            created_at,
                            updated_at
                        )
                        VALUES (?, ?, ?, ?)
                        ON CONFLICT (user_id)
                        DO UPDATE SET
                            status = EXCLUDED.status,
                            updated_at = EXCLUDED.updated_at
                        """,
                account.userId(),
                account.status().name(),
                Timestamp.from(account.createdAt()),
                Timestamp.from(account.updatedAt())
        );
    }

    @Override
    public Optional<CustomerAccount> findByUserId(
            UUID userId
    ) {

        return jdbc.query(
                        SELECT,
                        MAPPER,
                        userId
                )
                .stream()
                .findFirst();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<CustomerAccount> findByUserIdForUpdate(
            UUID userId
    ) {

        return jdbc.query(
                        SELECT + " FOR UPDATE",
                        MAPPER,
                        userId
                )
                .stream()
                .findFirst();
    }
}
