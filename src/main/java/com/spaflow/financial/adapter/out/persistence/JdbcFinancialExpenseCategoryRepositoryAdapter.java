package com.spaflow.financial.adapter.out.persistence;

import com.spaflow.financial.application.port.out.FinancialExpenseCategoryRepositoryPort;
import com.spaflow.financial.domain.model.FinancialExpenseCategory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcFinancialExpenseCategoryRepositoryAdapter
        implements FinancialExpenseCategoryRepositoryPort {

    private final JdbcTemplate jdbc;

    public JdbcFinancialExpenseCategoryRepositoryAdapter(
            JdbcTemplate jdbc
    ) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void insert(FinancialExpenseCategory value) {

        jdbc.update("""
                        INSERT INTO financial_expense_categories (
                            id,
                            tenant_id,
                            name,
                            description,
                            active,
                            created_at,
                            updated_at
                        )
                        VALUES (?, ?, ?, ?, ?, ?, ?)
                        """,
                value.id(),
                value.tenantId(),
                value.name(),
                value.description(),
                value.active(),
                Timestamp.from(value.createdAt()),
                Timestamp.from(value.updatedAt())
        );
    }

    @Override
    public Optional<FinancialExpenseCategory> findById(
            UUID tenantId,
            UUID categoryId
    ) {

        return jdbc.query("""
                        SELECT *
                        FROM financial_expense_categories
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                this::map,
                tenantId,
                categoryId
        ).stream().findFirst();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<FinancialExpenseCategory> findByIdForUpdate(
            UUID tenantId,
            UUID categoryId
    ) {

        return jdbc.query("""
                        SELECT *
                        FROM financial_expense_categories
                        WHERE tenant_id = ?
                          AND id = ?
                        FOR UPDATE
                        """,
                this::map,
                tenantId,
                categoryId
        ).stream().findFirst();
    }

    @Override
    public Optional<FinancialExpenseCategory> findByName(
            UUID tenantId,
            String name
    ) {

        return jdbc.query("""
                        SELECT *
                        FROM financial_expense_categories
                        WHERE tenant_id = ?
                          AND LOWER(name) = LOWER(?)
                        """,
                this::map,
                tenantId,
                name
        ).stream().findFirst();
    }

    @Override
    public List<FinancialExpenseCategory> findAll(
            UUID tenantId,
            Boolean active,
            int limit,
            long offset
    ) {

        return jdbc.query("""
                        SELECT *
                        FROM financial_expense_categories
                        WHERE tenant_id = ?
                          AND (
                              CAST(? AS BOOLEAN) IS NULL
                              OR active = CAST(? AS BOOLEAN)
                          )
                        ORDER BY LOWER(name), id
                        LIMIT ?
                        OFFSET ?
                        """,
                this::map,
                tenantId,
                active,
                active,
                limit,
                offset
        );
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean update(FinancialExpenseCategory value) {

        return jdbc.update("""
                        UPDATE financial_expense_categories
                        SET name = ?,
                            description = ?,
                            active = ?,
                            updated_at = ?
                        WHERE tenant_id = ?
                          AND id = ?
                          AND updated_at <= ?
                        """,
                value.name(),
                value.description(),
                value.active(),
                Timestamp.from(value.updatedAt()),
                value.tenantId(),
                value.id(),
                Timestamp.from(value.updatedAt())
        ) == 1;
    }

    private FinancialExpenseCategory map(
            ResultSet rs,
            int rowNum
    ) throws SQLException {

        return new FinancialExpenseCategory(
                rs.getObject("id", UUID.class),
                rs.getObject("tenant_id", UUID.class),
                rs.getString("name"),
                rs.getString("description"),
                rs.getBoolean("active"),
                rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("updated_at").toInstant()
        );
    }
}
