package com.spaflow.dashboard.adapter.out.persistence;

import com.spaflow.dashboard.application.port.out.FinancialTrendQueryPort;
import com.spaflow.financial.domain.model.FinancialTotal;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;

@Repository
public class JdbcFinancialTrendQueryAdapter
        implements FinancialTrendQueryPort {

    private static final String SQL = """
            WITH movements AS (
            
                SELECT
                    received_at AS occurred_at,
                    amount,
                    'CUSTOMER_PAYMENT' AS movement_type
                FROM financial_payments
                WHERE tenant_id = :tenantId
                    AND received_at >= :fromInclusive
                    AND received_at < :toExclusive
            
                UNION ALL
            
                SELECT
                    refunded_at AS occurred_at,
                    amount,
                    'CUSTOMER_REFUND' AS movement_type
                FROM financial_refunds
                WHERE tenant_id = :tenantId
                    AND refunded_at >= :fromInclusive
                    AND refunded_at < :toExclusive
            
                UNION ALL
            
                SELECT
                    paid_at AS occurred_at,
                    amount,
                    'EXPENSE_PAYMENT' AS movement_type
                FROM financial_expense_payments
                WHERE tenant_id = :tenantId
                    AND paid_at >= :fromInclusive
                    AND paid_at < :toExclusive
            
                UNION ALL
            
                SELECT
                    reversed_at AS occurred_at,
                    amount,
                    'EXPENSE_REVERSAL' AS movement_type
                FROM financial_expense_reversals
                WHERE tenant_id = :tenantId
                    AND reversed_at >= :fromInclusive
                    AND reversed_at < :toExclusive
            )
            
            SELECT
            
                CAST(
                    date_trunc(
                        :granularity,
                        timezone(:timezone, occurred_at)
                    ) AS date
                ) AS bucket_start,
            
                COALESCE(
                    SUM(amount) FILTER (
                        WHERE movement_type = 'CUSTOMER_PAYMENT'
                    ), 0
                ) AS customer_payments,
            
                COALESCE(
                    SUM(amount) FILTER (
                        WHERE movement_type = 'CUSTOMER_REFUND'
                    ), 0
                ) AS customer_refunds,
            
                COALESCE(
                    SUM(amount) FILTER (
                        WHERE movement_type = 'EXPENSE_PAYMENT'
                    ), 0
                ) AS expense_payments,
            
                COALESCE(
                    SUM(amount) FILTER (
                        WHERE movement_type = 'EXPENSE_REVERSAL'
                    ), 0
                ) AS expense_reversals
            
            FROM movements
            
            GROUP BY bucket_start
            
            ORDER BY bucket_start
            """;

    private final JdbcClient jdbc;

    public JdbcFinancialTrendQueryAdapter(
            JdbcClient jdbc
    ) {

        this.jdbc = Objects.requireNonNull(jdbc);
    }

    @Override
    public List<Bucket> summarize(Query query) {

        Objects.requireNonNull(query);

        String granularity = switch (query.granularity()) {

            case DAY -> "day";

            case WEEK -> "week";

            case MONTH -> "month";
        };

        return jdbc.sql(SQL)

                .param("tenantId", query.tenantId())

                .param(
                        "fromInclusive",
                        OffsetDateTime.ofInstant(
                                query.fromInclusive(),
                                ZoneOffset.UTC
                        )
                )

                .param(
                        "toExclusive",
                        OffsetDateTime.ofInstant(
                                query.toExclusive(),
                                ZoneOffset.UTC
                        )
                )

                .param(
                        "timezone",
                        query.timezone().getId()
                )

                .param(
                        "granularity",
                        granularity
                )

                .query((rs, rowNum) ->
                        new Bucket(

                                rs.getObject(
                                        "bucket_start",
                                        LocalDate.class
                                ),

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
                        )
                )

                .list();
    }
}
