package com.spaflow.financial.adapter.out.persistence;

import com.spaflow.financial.application.port.out.FinancialExpenseReversalRepositoryPort;
import com.spaflow.financial.domain.model.FinancialExpenseReversal;
import com.spaflow.financial.domain.model.Money;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcFinancialExpenseReversalRepositoryAdapter
        implements FinancialExpenseReversalRepositoryPort {

    private final JdbcTemplate jdbc;

    public JdbcFinancialExpenseReversalRepositoryAdapter(
            JdbcTemplate jdbc
    ) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void insert(FinancialExpenseReversal value) {

        jdbc.update("""
                        INSERT INTO financial_expense_reversals (
                            id,
                            tenant_id,
                            payment_id,
                            amount,
                            reason,
                            idempotency_key,
                            request_fingerprint,
                            reversed_at,
                            created_by,
                            created_at
                        )
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                value.id(),
                value.tenantId(),
                value.paymentId(),
                value.amount().amount(),
                value.reason(),
                value.idempotencyKey(),
                value.requestFingerprint(),
                Timestamp.from(value.reversedAt()),
                value.createdBy(),
                Timestamp.from(value.createdAt())
        );
    }

    @Override
    public Optional<FinancialExpenseReversal> findById(
            UUID tenantId,
            UUID reversalId
    ) {

        return jdbc.query("""
                        SELECT *
                        FROM financial_expense_reversals
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                this::map,
                tenantId,
                reversalId
        ).stream().findFirst();
    }

    @Override
    public Optional<FinancialExpenseReversal> findByIdempotencyKey(
            UUID tenantId,
            String idempotencyKey
    ) {

        return jdbc.query("""
                        SELECT *
                        FROM financial_expense_reversals
                        WHERE tenant_id = ?
                          AND idempotency_key = ?
                        """,
                this::map,
                tenantId,
                idempotencyKey
        ).stream().findFirst();
    }

    @Override
    public List<FinancialExpenseReversal> findByPaymentId(
            UUID tenantId,
            UUID paymentId,
            int limit,
            long offset
    ) {

        return jdbc.query("""
                        SELECT *
                        FROM financial_expense_reversals
                        WHERE tenant_id = ?
                          AND payment_id = ?
                        ORDER BY reversed_at DESC, id DESC
                        LIMIT ?
                        OFFSET ?
                        """,
                this::map,
                tenantId,
                paymentId,
                limit,
                offset
        );
    }

    @Override
    public BigDecimal sumByPaymentId(
            UUID tenantId,
            UUID paymentId
    ) {

        return jdbc.queryForObject("""
                        SELECT COALESCE(SUM(amount), 0)
                        FROM financial_expense_reversals
                        WHERE tenant_id = ?
                          AND payment_id = ?
                        """,
                BigDecimal.class,
                tenantId,
                paymentId
        );
    }

    @Override
    public BigDecimal sumByExpenseId(
            UUID tenantId,
            UUID expenseId
    ) {

        return jdbc.queryForObject("""
                        SELECT COALESCE(SUM(r.amount), 0)
                        FROM financial_expense_reversals r
                        INNER JOIN financial_expense_payments p
                            ON p.tenant_id = r.tenant_id
                           AND p.id = r.payment_id
                        WHERE r.tenant_id = ?
                          AND p.expense_id = ?
                        """,
                BigDecimal.class,
                tenantId,
                expenseId
        );
    }

    private FinancialExpenseReversal map(
            ResultSet rs,
            int rowNum
    ) throws SQLException {

        return new FinancialExpenseReversal(
                rs.getObject("id", UUID.class),
                rs.getObject("tenant_id", UUID.class),
                rs.getObject("payment_id", UUID.class),
                Money.of(rs.getBigDecimal("amount")),
                rs.getString("reason"),
                rs.getString("idempotency_key"),
                rs.getString("request_fingerprint"),
                rs.getTimestamp("reversed_at").toInstant(),
                rs.getObject("created_by", UUID.class),
                rs.getTimestamp("created_at").toInstant()
        );
    }
}
