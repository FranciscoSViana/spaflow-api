package com.spaflow.financial.adapter.out.persistence;

import com.spaflow.financial.application.port.out.CashFlowReadPort;
import com.spaflow.financial.domain.model.CashFlowSummary;
import com.spaflow.financial.domain.model.FinancialTotal;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Repository
public class JdbcCashFlowReadAdapter implements CashFlowReadPort {

    private final JdbcTemplate jdbc;

    public JdbcCashFlowReadAdapter(
            JdbcTemplate jdbc
    ) {
        this.jdbc = jdbc;
    }

    @Override
    public CashFlowSummary summarize(
            UUID tenantId,
            Instant fromInclusive,
            Instant toExclusive
    ) {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(fromInclusive);
        Objects.requireNonNull(toExclusive);

        return Objects.requireNonNull(
                jdbc.queryForObject(
                        """
                                WITH period AS (
                                    SELECT
                                        CAST(? AS UUID) AS tenant_id,
                                        CAST(? AS TIMESTAMPTZ) AS from_at,
                                        CAST(? AS TIMESTAMPTZ) AS to_at
                                )
                                SELECT
                                    (
                                        SELECT COALESCE(SUM(p.amount), 0)
                                        FROM financial_payments p
                                        CROSS JOIN period t
                                        WHERE p.tenant_id = t.tenant_id
                                          AND p.received_at >= t.from_at
                                          AND p.received_at < t.to_at
                                    ) AS customer_payments,
                                
                                    (
                                        SELECT COALESCE(SUM(r.amount), 0)
                                        FROM financial_refunds r
                                        CROSS JOIN period t
                                        WHERE r.tenant_id = t.tenant_id
                                          AND r.refunded_at >= t.from_at
                                          AND r.refunded_at < t.to_at
                                    ) AS customer_refunds,
                                
                                    (
                                        SELECT COALESCE(SUM(p.amount), 0)
                                        FROM financial_expense_payments p
                                        CROSS JOIN period t
                                        WHERE p.tenant_id = t.tenant_id
                                          AND p.paid_at >= t.from_at
                                          AND p.paid_at < t.to_at
                                    ) AS expense_payments,
                                
                                    (
                                        SELECT COALESCE(SUM(r.amount), 0)
                                        FROM financial_expense_reversals r
                                        CROSS JOIN period t
                                        WHERE r.tenant_id = t.tenant_id
                                          AND r.reversed_at >= t.from_at
                                          AND r.reversed_at < t.to_at
                                    ) AS expense_reversals
                                """,
                        (rs, rowNum) -> new CashFlowSummary(
                                fromInclusive,
                                toExclusive,
                                FinancialTotal.of(
                                        rs.getBigDecimal(
                                                "customer_payments"
                                        )
                                ),
                                FinancialTotal.of(
                                        rs.getBigDecimal(
                                                "customer_refunds"
                                        )
                                ),
                                FinancialTotal.of(
                                        rs.getBigDecimal(
                                                "expense_payments"
                                        )
                                ),
                                FinancialTotal.of(
                                        rs.getBigDecimal(
                                                "expense_reversals"
                                        )
                                )
                        ),
                        tenantId,
                        Timestamp.from(fromInclusive),
                        Timestamp.from(toExclusive)
                )
        );
    }
}
