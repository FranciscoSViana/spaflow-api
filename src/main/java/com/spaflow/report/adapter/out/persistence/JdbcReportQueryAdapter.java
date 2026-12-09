package com.spaflow.report.adapter.out.persistence;

import com.spaflow.report.application.port.out.ReportQueryPort;
import com.spaflow.report.domain.model.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Repository
public class JdbcReportQueryAdapter
        implements ReportQueryPort {

    private static final String BOOKINGS_FROM = """
            FROM appointments a
            
            INNER JOIN spa_services s
                ON s.tenant_id = a.tenant_id
                AND s.id = a.service_id
            
            INNER JOIN professionals p
                ON p.tenant_id = a.tenant_id
                AND p.id = a.professional_id
            
            WHERE a.tenant_id = :tenantId
            
                AND a.start_at >= :fromInclusive
            
                AND a.start_at < :toExclusive
            """;

    private static final String BOOKINGS_SELECT = """
            SELECT
                a.id AS booking_id,
                a.customer_id,
                a.service_id,
                s.name AS service_name,
                a.professional_id,
                p.full_name AS professional_name,
                a.status,
                a.start_at,
                a.end_at,
                a.duration_minutes_snapshot,
                a.created_at
            """;

    private static final String FINANCIAL_CTE = """
            WITH movements AS (
            
                SELECT
                    p.id AS movement_id,
                    'CUSTOMER_PAYMENT' AS movement_type,
                    p.receivable_id AS reference_id,
                    CAST(NULL AS UUID) AS original_payment_id,
                    p.received_at AS occurred_at,
                    p.method AS payment_method,
                    p.amount
            
                FROM financial_payments p
            
                WHERE p.tenant_id = :tenantId
                    AND p.received_at >= :fromInclusive
                    AND p.received_at < :toExclusive
            
                UNION ALL
            
                SELECT
                    r.id,
                    'CUSTOMER_REFUND',
                    p.receivable_id,
                    p.id,
                    r.refunded_at,
                    p.method,
                    r.amount
            
                FROM financial_refunds r
            
                INNER JOIN financial_payments p
                    ON p.tenant_id = r.tenant_id
                    AND p.id = r.payment_id
            
                WHERE r.tenant_id = :tenantId
                    AND r.refunded_at >= :fromInclusive
                    AND r.refunded_at < :toExclusive
            
                UNION ALL
            
                SELECT
                    p.id,
                    'EXPENSE_PAYMENT',
                    p.expense_id,
                    CAST(NULL AS UUID),
                    p.paid_at,
                    p.method,
                    p.amount
            
                FROM financial_expense_payments p
            
                WHERE p.tenant_id = :tenantId
                    AND p.paid_at >= :fromInclusive
                    AND p.paid_at < :toExclusive
            
                UNION ALL
            
                SELECT
                    r.id,
                    'EXPENSE_REVERSAL',
                    p.expense_id,
                    p.id,
                    r.reversed_at,
                    p.method,
                    r.amount
            
                FROM financial_expense_reversals r
            
                INNER JOIN financial_expense_payments p
                    ON p.tenant_id = r.tenant_id
                    AND p.id = r.payment_id
            
                WHERE r.tenant_id = :tenantId
                    AND r.reversed_at >= :fromInclusive
                    AND r.reversed_at < :toExclusive
            )
            """;

    private final JdbcClient jdbc;

    public JdbcReportQueryAdapter(JdbcClient jdbc) {

        this.jdbc = Objects.requireNonNull(jdbc);
    }

    @Override
    public long countBookings(
            QueryContext context,
            BookingReportFilter filter
    ) {

        String sql = "SELECT COUNT(*) "
                + BOOKINGS_FROM
                + bookingFilters(filter);

        return bindBookings(
                bindContext(jdbc.sql(sql), context),
                filter
        ).query(Long.class).single();
    }

    @Override
    public List<BookingReportItem> findBookings(
            QueryContext context,
            BookingReportFilter filter,
            long offset,
            int limit
    ) {

        String sql = BOOKINGS_SELECT
                + BOOKINGS_FROM
                + bookingFilters(filter)
                + """
                ORDER BY a.start_at DESC, a.id DESC
                LIMIT :limit OFFSET :offset
                """;

        return bindBookings(
                bindContext(jdbc.sql(sql), context),
                filter
        )
                .param("limit", limit)
                .param("offset", offset)
                .query((rs, rowNum) -> new BookingReportItem(

                        rs.getObject("booking_id", UUID.class),

                        rs.getObject("customer_id", UUID.class),

                        rs.getObject("service_id", UUID.class),

                        rs.getString("service_name"),

                        rs.getObject("professional_id", UUID.class),

                        rs.getString("professional_name"),

                        BookingReportStatus.valueOf(
                                rs.getString("status")
                        ),

                        rs.getObject(
                                "start_at",
                                OffsetDateTime.class
                        ).toInstant(),

                        rs.getObject(
                                "end_at",
                                OffsetDateTime.class
                        ).toInstant(),

                        rs.getInt("duration_minutes_snapshot"),

                        rs.getObject(
                                "created_at",
                                OffsetDateTime.class
                        ).toInstant()
                ))
                .list();
    }

    @Override
    public long countFinancial(
            QueryContext context,
            FinancialReportFilter filter
    ) {

        String sql = FINANCIAL_CTE
                + """
                SELECT COUNT(*)
                FROM movements
                WHERE 1 = 1
                """
                + financialFilters(filter);

        return bindFinancial(
                bindContext(jdbc.sql(sql), context),
                filter
        ).query(Long.class).single();
    }

    @Override
    public List<FinancialReportItem> findFinancial(
            QueryContext context,
            FinancialReportFilter filter,
            long offset,
            int limit
    ) {

        String sql = FINANCIAL_CTE
                + """
                SELECT
                    movement_id,
                    movement_type,
                    reference_id,
                    original_payment_id,
                    occurred_at,
                    payment_method,
                    amount
                FROM movements
                WHERE 1 = 1
                """
                + financialFilters(filter)
                + """
                ORDER BY
                    occurred_at DESC,
                    movement_type,
                    movement_id DESC
                LIMIT :limit OFFSET :offset
                """;

        return bindFinancial(
                bindContext(jdbc.sql(sql), context),
                filter
        )
                .param("limit", limit)
                .param("offset", offset)
                .query((rs, rowNum) -> FinancialReportItem.of(

                        rs.getObject("movement_id", UUID.class),

                        FinancialMovementType.valueOf(
                                rs.getString("movement_type")
                        ),

                        rs.getObject("reference_id", UUID.class),

                        rs.getObject(
                                "original_payment_id",
                                UUID.class
                        ),

                        rs.getObject(
                                "occurred_at",
                                OffsetDateTime.class
                        ).toInstant(),

                        rs.getString("payment_method"),

                        rs.getBigDecimal("amount")
                ))
                .list();
    }

    private String bookingFilters(BookingReportFilter filter) {

        var sql = new StringBuilder();

        if (filter.serviceId() != null) {

            sql.append("""
                    AND a.service_id = :serviceId
                    """);
        }

        if (filter.professionalId() != null) {

            sql.append("""
                    AND a.professional_id = :professionalId
                    """);
        }

        if (filter.customerId() != null) {

            sql.append("""
                    AND a.customer_id = :customerId
                    """);
        }

        if (filter.status() != null) {

            sql.append("""
                    AND a.status = :status
                    """);
        }

        return sql.toString();
    }

    private String financialFilters(FinancialReportFilter filter) {

        var sql = new StringBuilder();

        if (filter.movementType() != null) {

            sql.append("""
                    AND movement_type = :movementType
                    """);
        }

        if (filter.paymentMethod() != null) {

            sql.append("""
                    AND payment_method = :paymentMethod
                    """);
        }

        return sql.toString();
    }

    private JdbcClient.StatementSpec bindContext(
            JdbcClient.StatementSpec statement,
            QueryContext context
    ) {

        return statement
                .param("tenantId", context.tenantId())
                .param(
                        "fromInclusive",
                        OffsetDateTime.ofInstant(
                                context.fromInclusive(),
                                ZoneOffset.UTC
                        )
                )
                .param(
                        "toExclusive",
                        OffsetDateTime.ofInstant(
                                context.toExclusive(),
                                ZoneOffset.UTC
                        )
                );
    }

    private JdbcClient.StatementSpec bindBookings(
            JdbcClient.StatementSpec statement,
            BookingReportFilter filter
    ) {

        if (filter.serviceId() != null) {

            statement.param("serviceId", filter.serviceId());
        }

        if (filter.professionalId() != null) {

            statement.param(
                    "professionalId",
                    filter.professionalId()
            );
        }

        if (filter.customerId() != null) {

            statement.param("customerId", filter.customerId());
        }

        if (filter.status() != null) {

            statement.param("status", filter.status().name());
        }

        return statement;
    }

    private JdbcClient.StatementSpec bindFinancial(
            JdbcClient.StatementSpec statement,
            FinancialReportFilter filter
    ) {

        if (filter.movementType() != null) {

            statement.param(
                    "movementType",
                    filter.movementType().name()
            );
        }

        if (filter.paymentMethod() != null) {

            statement.param(
                    "paymentMethod",
                    filter.paymentMethod()
            );
        }

        return statement;
    }
}
