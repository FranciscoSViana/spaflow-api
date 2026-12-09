package com.spaflow.dashboard.adapter.out.persistence;

import com.spaflow.dashboard.application.port.out.PerformanceDashboardQueryPort;
import com.spaflow.dashboard.domain.model.BookingDemandItem;
import com.spaflow.dashboard.domain.model.BookingStatusSummary;
import com.spaflow.dashboard.domain.model.CustomerPerformanceSummary;
import com.spaflow.dashboard.domain.model.PerformanceItem;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.DayOfWeek;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Repository
public class JdbcPerformanceDashboardQueryAdapter
        implements PerformanceDashboardQueryPort {

    private static final String STATUS_COLUMNS = """
            COUNT(*) FILTER (
                WHERE a.status = 'PENDING_CONFIRMATION'
            ) AS pending_confirmation,
            
            COUNT(*) FILTER (
                WHERE a.status = 'CONFIRMED'
            ) AS confirmed,
            
            COUNT(*) FILTER (
                WHERE a.status = 'COMPLETED'
            ) AS completed,
            
            COUNT(*) FILTER (
                WHERE a.status = 'CANCELLED'
            ) AS cancelled,
            
            COUNT(*) FILTER (
                WHERE a.status = 'NO_SHOW'
            ) AS no_show,
            
            COUNT(*) FILTER (
                WHERE a.status = 'EXPIRED'
            ) AS expired
            """;

    private static final String COMPLETED_MINUTES = """
            COALESCE(
                SUM(a.duration_minutes_snapshot) FILTER (
                    WHERE a.status = 'COMPLETED'
                ),
                0
            ) AS completed_minutes
            """;

    private static final String BASE_FILTER = """
            WHERE a.tenant_id = :tenantId
                AND a.start_at >= :fromInclusive
                AND a.start_at < :toExclusive
            """;

    private static final String CUSTOMER_SQL = """
            WITH period_bookings AS (
            
                SELECT
                    a.customer_id,
                    a.status
                FROM appointments a
                WHERE a.tenant_id = :tenantId
                    AND a.start_at >= :fromInclusive
                    AND a.start_at < :toExclusive
            
            ),
            
            attended_customers AS (
            
                SELECT
                    customer_id,
                    COUNT(*) AS completed_count
                FROM period_bookings
                WHERE status = 'COMPLETED'
                GROUP BY customer_id
            
            ),
            
            classified_customers AS (
            
                SELECT
                    c.customer_id,
                    c.completed_count,
            
                    EXISTS (
                        SELECT 1
                        FROM appointments previous
            
                        WHERE previous.tenant_id = :tenantId
            
                            AND previous.customer_id =
                                c.customer_id
            
                            AND previous.status = 'COMPLETED'
            
                            AND previous.start_at <
                                :fromInclusive
            
                    ) AS returning_customer
            
                FROM attended_customers c
            
            )
            
            SELECT
            
                (
                    SELECT COUNT(*)
                    FROM customers c
            
                    WHERE c.tenant_id = :tenantId
            
                        AND c.created_at >= :fromInclusive
            
                        AND c.created_at < :toExclusive
            
                ) AS registered_customers,
            
                (
                    SELECT COUNT(DISTINCT customer_id)
                    FROM period_bookings
            
                ) AS booked_customers,
            
                COUNT(*) AS attended_customers,
            
                COUNT(*) FILTER (
                    WHERE NOT returning_customer
                ) AS new_customers,
            
                COUNT(*) FILTER (
                    WHERE returning_customer
                ) AS returning_customers,
            
                COALESCE(
                    SUM(completed_count),
                    0
                ) AS completed_appointments
            
            FROM classified_customers
            """;

    private final JdbcClient jdbc;

    public JdbcPerformanceDashboardQueryAdapter(
            JdbcClient jdbc
    ) {

        this.jdbc = Objects.requireNonNull(jdbc);
    }

    @Override
    public List<PerformanceItem> summarizeServices(
            Query query
    ) {

        Objects.requireNonNull(query);

        String sql = """
                SELECT
                
                    a.service_id AS item_id,
                
                    s.name AS item_name,
                
                """

                + STATUS_COLUMNS

                + ",\n"

                + COMPLETED_MINUTES

                + """
                FROM appointments a
                
                INNER JOIN spa_services s
                
                    ON s.tenant_id = a.tenant_id
                
                    AND s.id = a.service_id
                
                """

                + BASE_FILTER

                + optionalFilters(query)

                + """
                GROUP BY
                    a.service_id,
                    s.name
                
                ORDER BY
                    COUNT(*) DESC,
                    s.name,
                    a.service_id
                """;

        return bind(sql, query)

                .query(this::mapPerformanceItem)

                .list();
    }

    @Override
    public List<PerformanceItem> summarizeProfessionals(
            Query query
    ) {

        Objects.requireNonNull(query);

        String sql = """
                SELECT
                
                    a.professional_id AS item_id,
                
                    p.full_name AS item_name,
                
                """

                + STATUS_COLUMNS

                + ",\n"

                + COMPLETED_MINUTES

                + """
                FROM appointments a
                
                INNER JOIN professionals p
                
                    ON p.tenant_id = a.tenant_id
                
                    AND p.id = a.professional_id
                
                """

                + BASE_FILTER

                + optionalFilters(query)

                + """
                GROUP BY
                    a.professional_id,
                    p.full_name
                
                ORDER BY
                    COUNT(*) DESC,
                    p.full_name,
                    a.professional_id
                """;

        return bind(sql, query)

                .query(this::mapPerformanceItem)

                .list();
    }

    @Override
    public CustomerPerformanceSummary summarizeCustomers(
            Query query
    ) {

        Objects.requireNonNull(query);

        if (query.professionalId() != null
                || query.serviceId() != null) {

            throw new IllegalArgumentException(
                    "Customer summary does not support filters"
            );
        }

        return bind(CUSTOMER_SQL, query)

                .query((rs, rowNum) ->
                        new CustomerPerformanceSummary(

                                rs.getLong(
                                        "registered_customers"
                                ),

                                rs.getLong(
                                        "booked_customers"
                                ),

                                rs.getLong(
                                        "attended_customers"
                                ),

                                rs.getLong(
                                        "new_customers"
                                ),

                                rs.getLong(
                                        "returning_customers"
                                ),

                                rs.getLong(
                                        "completed_appointments"
                                )
                        )
                )

                .single();
    }

    @Override
    public List<BookingDemandItem> summarizeDemand(
            Query query
    ) {

        Objects.requireNonNull(query);

        String sql = """
                SELECT
                
                    CAST(
                        EXTRACT(
                            ISODOW FROM timezone(
                                :timezone,
                                a.start_at
                            )
                        ) AS integer
                    ) AS day_of_week,
                
                    CAST(
                        EXTRACT(
                            HOUR FROM timezone(
                                :timezone,
                                a.start_at
                            )
                        ) AS integer
                    ) AS booking_hour,
                
                """

                + STATUS_COLUMNS

                + """
                FROM appointments a
                """

                + BASE_FILTER

                + optionalFilters(query)

                + """
                GROUP BY
                    day_of_week,
                    booking_hour
                
                ORDER BY
                    day_of_week,
                    booking_hour
                """;

        return bind(sql, query)

                .param(
                        "timezone",
                        query.timezone().getId()
                )

                .query((rs, rowNum) ->
                        new BookingDemandItem(

                                DayOfWeek.of(
                                        rs.getInt("day_of_week")
                                ),

                                rs.getInt("booking_hour"),

                                mapBookings(rs)
                        )
                )

                .list();
    }

    private String optionalFilters(Query query) {

        StringBuilder sql = new StringBuilder();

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

        return sql.toString();
    }

    private JdbcClient.StatementSpec bind(

            String sql,

            Query query

    ) {

        var statement = jdbc.sql(sql)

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

        return statement;
    }

    private PerformanceItem mapPerformanceItem(

            ResultSet rs,

            int rowNum

    ) throws SQLException {

        return new PerformanceItem(

                rs.getObject(
                        "item_id",
                        UUID.class
                ),

                rs.getString("item_name"),

                mapBookings(rs),

                rs.getLong("completed_minutes")
        );
    }

    private BookingStatusSummary mapBookings(
            ResultSet rs
    ) throws SQLException {

        return new BookingStatusSummary(

                rs.getLong("pending_confirmation"),

                rs.getLong("confirmed"),

                rs.getLong("completed"),

                rs.getLong("cancelled"),

                rs.getLong("no_show"),

                rs.getLong("expired")
        );
    }
}
