package com.spaflow.dashboard.adapter.out.persistence;

import com.spaflow.dashboard.application.port.out.ReceivablesDashboardQueryPort;
import com.spaflow.dashboard.domain.model.ReceivablesDashboard;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Repository
public class JdbcReceivablesDashboardQueryAdapter implements ReceivablesDashboardQueryPort {

    private static final String SQL = """
            WITH payment_totals AS (
                SELECT
                    p.receivable_id,
                    SUM(p.amount) AS paid_amount
                FROM financial_payments p
                WHERE p.tenant_id = :tenantId
                GROUP BY p.receivable_id
            ),
            refund_totals AS (
                SELECT
                    p.receivable_id,
                    SUM(f.amount) AS refunded_amount
                FROM financial_refunds f
                INNER JOIN financial_payments p
                    ON p.tenant_id = f.tenant_id
                    AND p.id = f.payment_id
                WHERE f.tenant_id = :tenantId
                GROUP BY p.receivable_id
            )
            SELECT
                COUNT(*) FILTER (
                    WHERE r.status = 'OPEN'
                ) AS open_count,
            
                COUNT(*) FILTER (
                    WHERE r.status = 'PARTIALLY_PAID'
                ) AS partially_paid_count,
            
                COUNT(*) FILTER (
                    WHERE r.status = 'PAID'
                ) AS paid_count,
            
                COUNT(*) FILTER (
                    WHERE r.status = 'CANCELLED'
                ) AS cancelled_count,
            
                COALESCE(
                    SUM(r.original_amount) FILTER (
                        WHERE r.status <> 'CANCELLED'
                    ), 0
                ) AS original_amount,
            
                COALESCE(
                    SUM(r.discount_amount) FILTER (
                        WHERE r.status <> 'CANCELLED'
                    ), 0
                ) AS discount_amount,
            
                COALESCE(
                    SUM(p.paid_amount) FILTER (
                        WHERE r.status <> 'CANCELLED'
                    ), 0
                ) AS gross_paid_amount,
            
                COALESCE(
                    SUM(f.refunded_amount) FILTER (
                        WHERE r.status <> 'CANCELLED'
                    ), 0
                ) AS refunded_amount
            
            FROM financial_receivables r
            
            LEFT JOIN payment_totals p
                ON p.receivable_id = r.id
            
            LEFT JOIN refund_totals f
                ON f.receivable_id = r.id
            
            WHERE r.tenant_id = :tenantId
            """;

    private final JdbcClient jdbc;

    public JdbcReceivablesDashboardQueryAdapter(
            JdbcClient jdbc
    ) {

        this.jdbc = Objects.requireNonNull(jdbc);
    }

    @Override
    public ReceivablesDashboard summarize(

            UUID tenantId,

            Instant generatedAt

    ) {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(generatedAt);

        return jdbc.sql(SQL)

                .param("tenantId", tenantId)

                .query((rs, rowNum) ->
                        new ReceivablesDashboard(

                                generatedAt,

                                rs.getLong("open_count"),

                                rs.getLong("partially_paid_count"),

                                rs.getLong("paid_count"),

                                rs.getLong("cancelled_count"),

                                rs.getBigDecimal("original_amount"),

                                rs.getBigDecimal("discount_amount"),

                                rs.getBigDecimal("gross_paid_amount"),

                                rs.getBigDecimal("refunded_amount")
                        )
                )

                .single();
    }
}
