package com.spaflow.dashboard.adapter.out.persistence;

import com.spaflow.dashboard.application.port.out.PaymentMethodsDashboardQueryPort;
import com.spaflow.dashboard.domain.model.PaymentMethodsDashboard;
import com.spaflow.financial.domain.model.PaymentMethod;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Repository
public class JdbcPaymentMethodsDashboardQueryAdapter
        implements PaymentMethodsDashboardQueryPort {

    private static final String SQL = """
            WITH movements AS (
            
                SELECT
                    p.method,
                    p.amount,
                    'PAYMENT' AS movement_type
                FROM financial_payments p
                WHERE p.tenant_id = :tenantId
                    AND p.received_at >= :fromInclusive
                    AND p.received_at < :toExclusive
            
                UNION ALL
            
                SELECT
                    p.method,
                    r.amount,
                    'REFUND' AS movement_type
                FROM financial_refunds r
            
                INNER JOIN financial_payments p
                    ON p.tenant_id = r.tenant_id
                    AND p.id = r.payment_id
            
                WHERE r.tenant_id = :tenantId
                    AND r.refunded_at >= :fromInclusive
                    AND r.refunded_at < :toExclusive
            )
            
            SELECT
            
                method,
            
                COUNT(*) FILTER (
                    WHERE movement_type = 'PAYMENT'
                ) AS payment_count,
            
                COUNT(*) FILTER (
                    WHERE movement_type = 'REFUND'
                ) AS refund_count,
            
                COALESCE(
                    SUM(amount) FILTER (
                        WHERE movement_type = 'PAYMENT'
                    ), 0
                ) AS gross_receipts,
            
                COALESCE(
                    SUM(amount) FILTER (
                        WHERE movement_type = 'REFUND'
                    ), 0
                ) AS refunds
            
            FROM movements
            
            GROUP BY method
            
            ORDER BY gross_receipts DESC, method
            """;

    private final JdbcClient jdbc;

    public JdbcPaymentMethodsDashboardQueryAdapter(
            JdbcClient jdbc
    ) {

        this.jdbc = Objects.requireNonNull(jdbc);
    }

    @Override
    public List<PaymentMethodsDashboard.Item> summarize(

            UUID tenantId,

            Instant fromInclusive,

            Instant toExclusive

    ) {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(fromInclusive);
        Objects.requireNonNull(toExclusive);

        if (!fromInclusive.isBefore(toExclusive)) {

            throw new IllegalArgumentException(
                    "Invalid payment methods period"
            );
        }

        return jdbc.sql(SQL)

                .param("tenantId", tenantId)

                .param(
                        "fromInclusive",
                        OffsetDateTime.ofInstant(
                                fromInclusive,
                                ZoneOffset.UTC
                        )
                )

                .param(
                        "toExclusive",
                        OffsetDateTime.ofInstant(
                                toExclusive,
                                ZoneOffset.UTC
                        )
                )

                .query((rs, rowNum) ->
                        new PaymentMethodsDashboard.Item(

                                PaymentMethod.valueOf(
                                        rs.getString("method")
                                ),

                                rs.getLong("payment_count"),

                                rs.getLong("refund_count"),

                                rs.getBigDecimal(
                                        "gross_receipts"
                                ),

                                rs.getBigDecimal("refunds")
                        )
                )

                .list();
    }
}
