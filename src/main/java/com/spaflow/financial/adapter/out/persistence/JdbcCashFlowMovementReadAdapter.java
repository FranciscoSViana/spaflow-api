package com.spaflow.financial.adapter.out.persistence;

import com.spaflow.financial.application.port.out.CashFlowMovementReadPort;
import com.spaflow.financial.domain.model.CashFlowMovement;
import com.spaflow.financial.domain.model.CashFlowMovementType;
import com.spaflow.financial.domain.model.Money;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Repository
public class JdbcCashFlowMovementReadAdapter
        implements CashFlowMovementReadPort {

    private final JdbcTemplate jdbc;

    public JdbcCashFlowMovementReadAdapter(
            JdbcTemplate jdbc
    ) {

        this.jdbc = jdbc;
    }

    @Override
    public List<CashFlowMovement> findMovements(
            UUID tenantId,
            Instant fromInclusive,
            Instant toExclusive,
            CashFlowMovementType type,
            int limit,
            long offset
    ) {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(fromInclusive);
        Objects.requireNonNull(toExclusive);

        if (!fromInclusive.isBefore(toExclusive)
                || limit < 1
                || limit > 101
                || offset < 0
                || offset > 100_000L) {

            throw new IllegalArgumentException(
                    "Invalid cash flow query parameters"
            );
        }

        String movementType = type == null
                ? null
                : type.name();

        return jdbc.query(
                """
                        WITH period AS (
                            SELECT
                                CAST(? AS UUID) AS tenant_id,
                                CAST(? AS TIMESTAMPTZ) AS from_at,
                                CAST(? AS TIMESTAMPTZ) AS to_at,
                                CAST(? AS VARCHAR) AS movement_type
                        ),
                        movements AS (
                            SELECT
                                p.id,
                                p.tenant_id,
                                'CUSTOMER_PAYMENT' AS movement_type,
                                p.receivable_id AS reference_id,
                                p.amount,
                                p.received_at AS occurred_at
                            FROM financial_payments p
                            CROSS JOIN period t
                            WHERE p.tenant_id = t.tenant_id
                              AND p.received_at >= t.from_at
                              AND p.received_at < t.to_at
                              AND (
                                  t.movement_type IS NULL
                                  OR t.movement_type = 'CUSTOMER_PAYMENT'
                              )
                        
                            UNION ALL
                        
                            SELECT
                                r.id,
                                r.tenant_id,
                                'CUSTOMER_REFUND',
                                r.payment_id,
                                r.amount,
                                r.refunded_at
                            FROM financial_refunds r
                            CROSS JOIN period t
                            WHERE r.tenant_id = t.tenant_id
                              AND r.refunded_at >= t.from_at
                              AND r.refunded_at < t.to_at
                              AND (
                                  t.movement_type IS NULL
                                  OR t.movement_type = 'CUSTOMER_REFUND'
                              )
                        
                            UNION ALL
                        
                            SELECT
                                p.id,
                                p.tenant_id,
                                'EXPENSE_PAYMENT',
                                p.expense_id,
                                p.amount,
                                p.paid_at
                            FROM financial_expense_payments p
                            CROSS JOIN period t
                            WHERE p.tenant_id = t.tenant_id
                              AND p.paid_at >= t.from_at
                              AND p.paid_at < t.to_at
                              AND (
                                  t.movement_type IS NULL
                                  OR t.movement_type = 'EXPENSE_PAYMENT'
                              )
                        
                            UNION ALL
                        
                            SELECT
                                r.id,
                                r.tenant_id,
                                'EXPENSE_REVERSAL',
                                r.payment_id,
                                r.amount,
                                r.reversed_at
                            FROM financial_expense_reversals r
                            CROSS JOIN period t
                            WHERE r.tenant_id = t.tenant_id
                              AND r.reversed_at >= t.from_at
                              AND r.reversed_at < t.to_at
                              AND (
                                  t.movement_type IS NULL
                                  OR t.movement_type = 'EXPENSE_REVERSAL'
                              )
                        )
                        SELECT
                            id,
                            tenant_id,
                            movement_type,
                            reference_id,
                            amount,
                            occurred_at
                        FROM movements
                        ORDER BY
                            occurred_at DESC,
                            movement_type ASC,
                            id DESC
                        LIMIT ?
                        OFFSET ?
                        """,
                (rs, rowNum) -> new CashFlowMovement(
                        rs.getObject(
                                "id",
                                UUID.class
                        ),
                        rs.getObject(
                                "tenant_id",
                                UUID.class
                        ),
                        CashFlowMovementType.valueOf(
                                rs.getString("movement_type")
                        ),
                        rs.getObject(
                                "reference_id",
                                UUID.class
                        ),
                        Money.of(
                                rs.getBigDecimal("amount")
                        ),
                        rs.getTimestamp(
                                "occurred_at"
                        ).toInstant()
                ),
                tenantId,
                Timestamp.from(fromInclusive),
                Timestamp.from(toExclusive),
                movementType,
                limit,
                offset
        );
    }
}
