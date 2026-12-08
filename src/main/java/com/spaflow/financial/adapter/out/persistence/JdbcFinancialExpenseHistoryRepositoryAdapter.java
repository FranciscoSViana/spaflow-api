package com.spaflow.financial.adapter.out.persistence;

import com.spaflow.financial.application.port.out.FinancialExpenseHistoryRepositoryPort;
import com.spaflow.financial.domain.model.ExpenseEventType;
import com.spaflow.financial.domain.model.ExpenseStatus;
import com.spaflow.financial.domain.model.FinancialExpenseHistory;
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
public class JdbcFinancialExpenseHistoryRepositoryAdapter
        implements FinancialExpenseHistoryRepositoryPort {

    private final JdbcTemplate jdbc;

    public JdbcFinancialExpenseHistoryRepositoryAdapter(
            JdbcTemplate jdbc
    ) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void insert(FinancialExpenseHistory value) {

        jdbc.update("""
                        INSERT INTO financial_expense_history (
                            id,
                            tenant_id,
                            expense_id,
                            event_type,
                            previous_status,
                            new_status,
                            payment_id,
                            reversal_id,
                            reason,
                            idempotency_key,
                            request_fingerprint,
                            expense_version,
                            actor_id,
                            created_at
                        )
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                value.id(),
                value.tenantId(),
                value.expenseId(),
                value.eventType().name(),
                value.previousStatus() == null
                        ? null
                        : value.previousStatus().name(),
                value.newStatus().name(),
                value.paymentId(),
                value.reversalId(),
                value.reason(),
                value.idempotencyKey(),
                value.requestFingerprint(),
                value.expenseVersion(),
                value.actorId(),
                Timestamp.from(value.createdAt())
        );
    }

    @Override
    public Optional<FinancialExpenseHistory> findByOperation(
            UUID tenantId,
            ExpenseEventType eventType,
            String idempotencyKey
    ) {

        return jdbc.query("""
                        SELECT *
                        FROM financial_expense_history
                        WHERE tenant_id = ?
                          AND event_type = ?
                          AND idempotency_key = ?
                        """,
                this::map,
                tenantId,
                eventType.name(),
                idempotencyKey
        ).stream().findFirst();
    }

    @Override
    public List<FinancialExpenseHistory> findByExpenseId(
            UUID tenantId,
            UUID expenseId,
            int limit,
            long offset
    ) {

        return jdbc.query("""
                        SELECT *
                        FROM financial_expense_history
                        WHERE tenant_id = ?
                          AND expense_id = ?
                        ORDER BY expense_version DESC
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

    private FinancialExpenseHistory map(
            ResultSet rs,
            int rowNum
    ) throws SQLException {

        String previousStatus =
                rs.getString("previous_status");

        return new FinancialExpenseHistory(
                rs.getObject("id", UUID.class),
                rs.getObject("tenant_id", UUID.class),
                rs.getObject("expense_id", UUID.class),
                ExpenseEventType.valueOf(
                        rs.getString("event_type")
                ),
                previousStatus == null
                        ? null
                        : ExpenseStatus.valueOf(previousStatus),
                ExpenseStatus.valueOf(
                        rs.getString("new_status")
                ),
                rs.getObject("payment_id", UUID.class),
                rs.getObject("reversal_id", UUID.class),
                rs.getString("reason"),
                rs.getString("idempotency_key"),
                rs.getString("request_fingerprint"),
                rs.getLong("expense_version"),
                rs.getObject("actor_id", UUID.class),
                rs.getTimestamp("created_at").toInstant()
        );
    }
}
