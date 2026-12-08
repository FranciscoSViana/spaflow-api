package com.spaflow.financial.adapter.out.persistence;

import com.spaflow.financial.application.port.out.FinancialExpensePaymentRepositoryPort;
import com.spaflow.financial.domain.model.FinancialExpensePayment;
import com.spaflow.financial.domain.model.Money;
import com.spaflow.financial.domain.model.PaymentMethod;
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
public class JdbcFinancialExpensePaymentRepositoryAdapter
        implements FinancialExpensePaymentRepositoryPort {

    private final JdbcTemplate jdbc;

    public JdbcFinancialExpensePaymentRepositoryAdapter(
            JdbcTemplate jdbc
    ) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void insert(FinancialExpensePayment value) {

        jdbc.update("""
                        INSERT INTO financial_expense_payments (
                            id,
                            tenant_id,
                            expense_id,
                            amount,
                            method,
                            idempotency_key,
                            request_fingerprint,
                            notes,
                            paid_at,
                            created_by,
                            created_at
                        )
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                value.id(),
                value.tenantId(),
                value.expenseId(),
                value.amount().amount(),
                value.method().name(),
                value.idempotencyKey(),
                value.requestFingerprint(),
                value.notes(),
                Timestamp.from(value.paidAt()),
                value.createdBy(),
                Timestamp.from(value.createdAt())
        );
    }

    @Override
    public Optional<FinancialExpensePayment> findById(
            UUID tenantId,
            UUID paymentId
    ) {

        return jdbc.query("""
                        SELECT *
                        FROM financial_expense_payments
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                this::map,
                tenantId,
                paymentId
        ).stream().findFirst();
    }

    @Override
    public Optional<FinancialExpensePayment> findByIdempotencyKey(
            UUID tenantId,
            String idempotencyKey
    ) {

        return jdbc.query("""
                        SELECT *
                        FROM financial_expense_payments
                        WHERE tenant_id = ?
                          AND idempotency_key = ?
                        """,
                this::map,
                tenantId,
                idempotencyKey
        ).stream().findFirst();
    }

    @Override
    public List<FinancialExpensePayment> findByExpenseId(
            UUID tenantId,
            UUID expenseId,
            int limit,
            long offset
    ) {

        return jdbc.query("""
                        SELECT *
                        FROM financial_expense_payments
                        WHERE tenant_id = ?
                          AND expense_id = ?
                        ORDER BY paid_at DESC, id DESC
                        LIMIT ?
                        OFFSET ?
                        """,
                this::map,
                tenantId,
                expenseId,
                limit,
                offset
        );
    }

    @Override
    public BigDecimal sumByExpenseId(
            UUID tenantId,
            UUID expenseId
    ) {

        return jdbc.queryForObject("""
                        SELECT COALESCE(SUM(amount), 0)
                        FROM financial_expense_payments
                        WHERE tenant_id = ?
                          AND expense_id = ?
                        """,
                BigDecimal.class,
                tenantId,
                expenseId
        );
    }

    private FinancialExpensePayment map(
            ResultSet rs,
            int rowNum
    ) throws SQLException {

        return new FinancialExpensePayment(
                rs.getObject("id", UUID.class),
                rs.getObject("tenant_id", UUID.class),
                rs.getObject("expense_id", UUID.class),
                Money.of(rs.getBigDecimal("amount")),
                PaymentMethod.valueOf(
                        rs.getString("method")
                ),
                rs.getString("idempotency_key"),
                rs.getString("request_fingerprint"),
                rs.getString("notes"),
                rs.getTimestamp("paid_at").toInstant(),
                rs.getObject("created_by", UUID.class),
                rs.getTimestamp("created_at").toInstant()
        );
    }
}
