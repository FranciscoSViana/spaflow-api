package com.spaflow.dashboard.adapter.out.persistence;

import com.spaflow.dashboard.application.port.out.RevenuePerformanceQueryPort;
import com.spaflow.dashboard.domain.model.RevenueMetrics;
import com.spaflow.dashboard.domain.model.RevenuePerformanceItem;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Repository
public class JdbcRevenuePerformanceQueryAdapter
        implements RevenuePerformanceQueryPort {

    private static final String MOVEMENTS_SQL = """
            WITH movements AS (
            
                SELECT
            
                    p.tenant_id,
            
                    p.receivable_id,
            
                    p.amount AS gross_receipts,
            
                    CAST(0 AS NUMERIC) AS refunds,
            
                    1 AS payment_count,
            
                    0 AS refund_count
            
                FROM financial_payments p
            
                WHERE p.tenant_id = :tenantId
            
                    AND p.received_at >= :fromInclusive
            
                    AND p.received_at < :toExclusive
            
                UNION ALL
            
                SELECT
            
                    r.tenant_id,
            
                    p.receivable_id,
            
                    CAST(0 AS NUMERIC) AS gross_receipts,
            
                    r.amount AS refunds,
            
                    0 AS payment_count,
            
                    1 AS refund_count
            
                FROM financial_refunds r
            
                INNER JOIN financial_payments p
            
                    ON p.tenant_id = r.tenant_id
            
                    AND p.id = r.payment_id
            
                WHERE r.tenant_id = :tenantId
            
                    AND r.refunded_at >= :fromInclusive
            
                    AND r.refunded_at < :toExclusive
            
            )
            """;

    private static final String METRICS_SQL = """
            SUM(m.gross_receipts) AS gross_receipts,
            
            SUM(m.refunds) AS refunds,
            
            SUM(m.payment_count) AS payment_count,
            
            SUM(m.refund_count) AS refund_count,
            
            COUNT(DISTINCT a.id) FILTER (
            
                WHERE m.payment_count > 0
            
            ) AS paid_appointments
            
            FROM movements m
            
            INNER JOIN financial_receivables fr
            
                ON fr.tenant_id = m.tenant_id
            
                AND fr.id = m.receivable_id
            
            INNER JOIN appointments a
            
                ON a.tenant_id = fr.tenant_id
            
                AND a.id = fr.appointment_id
            
            """;

    private final JdbcClient jdbc;

    public JdbcRevenuePerformanceQueryAdapter(
            JdbcClient jdbc
    ) {

        this.jdbc = Objects.requireNonNull(jdbc);
    }

    @Override
    public List<RevenuePerformanceItem> summarize(
            Query query
    ) {

        Objects.requireNonNull(query);

        String select = switch (query.dimension()) {

            case SERVICE -> """
                    SELECT
                    
                        a.service_id AS item_id,
                    
                        s.name AS item_name,
                    
                    """;

            case PROFESSIONAL -> """
                    SELECT
                    
                        a.professional_id AS item_id,
                    
                        p.full_name AS item_name,
                    
                    """;
        };

        String join = switch (query.dimension()) {

            case SERVICE -> """
                    INNER JOIN spa_services s
                    
                        ON s.tenant_id = a.tenant_id
                    
                        AND s.id = a.service_id
                    
                    """;

            case PROFESSIONAL -> """
                    INNER JOIN professionals p
                    
                        ON p.tenant_id = a.tenant_id
                    
                        AND p.id = a.professional_id
                    
                    """;
        };

        String grouping = switch (query.dimension()) {

            case SERVICE -> """
                    GROUP BY
                    
                        a.service_id,
                    
                        s.name
                    
                    """;

            case PROFESSIONAL -> """
                    GROUP BY
                    
                        a.professional_id,
                    
                        p.full_name
                    
                    """;
        };

        StringBuilder sql = new StringBuilder()

                .append(MOVEMENTS_SQL)

                .append(select)

                .append(METRICS_SQL)

                .append(join)

                .append("""
                        WHERE a.tenant_id = :tenantId
                        """);

        if (query.professionalId() != null) {

            sql.append("""
                    AND a.professional_id = :professionalId
                    """);
        }

        if (query.serviceId() != null) {

            sql.append("""
                    AND a.service_id = :serviceId
                    """);
        }

        sql.append(grouping);

        sql.append("""
                ORDER BY
                
                    SUM(m.gross_receipts)
                        - SUM(m.refunds) DESC,
                
                    item_name,
                
                    item_id
                """);

        var statement = jdbc.sql(sql.toString())

                .param(
                        "tenantId",
                        query.tenantId()
                )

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
                );

        if (query.professionalId() != null) {

            statement.param(
                    "professionalId",
                    query.professionalId()
            );
        }

        if (query.serviceId() != null) {

            statement.param(
                    "serviceId",
                    query.serviceId()
            );
        }

        return statement.query(

                (rs, rowNum) -> new RevenuePerformanceItem(

                        rs.getObject(
                                "item_id",
                                UUID.class
                        ),

                        rs.getString("item_name"),

                        new RevenueMetrics(

                                rs.getBigDecimal(
                                        "gross_receipts"
                                ),

                                rs.getBigDecimal(
                                        "refunds"
                                ),

                                rs.getLong(
                                        "payment_count"
                                ),

                                rs.getLong(
                                        "refund_count"
                                ),

                                rs.getLong(
                                        "paid_appointments"
                                )
                        )
                )

        ).list();
    }
}
