package com.spaflow.dashboard.adapter.out.persistence;

import com.spaflow.dashboard.application.port.out.BookingTrendQueryPort;
import com.spaflow.dashboard.domain.model.BookingStatusSummary;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;

@Repository
public class JdbcBookingTrendQueryAdapter
        implements BookingTrendQueryPort {

    private static final String BASE_SQL = """
            SELECT
            
                CAST(
                    date_trunc(
                        :granularity,
                        timezone(:timezone, a.start_at)
                    ) AS date
                ) AS bucket_start,
            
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
            
            FROM appointments a
            
            WHERE a.tenant_id = :tenantId
            
              AND a.start_at >= :fromInclusive
            
              AND a.start_at < :toExclusive
            """;

    private final JdbcClient jdbc;

    public JdbcBookingTrendQueryAdapter(
            JdbcClient jdbc
    ) {

        this.jdbc = Objects.requireNonNull(jdbc);
    }

    @Override
    public List<Bucket> summarize(Query query) {

        Objects.requireNonNull(query);

        String granularity = switch (
                query.granularity()
                ) {

            case DAY -> "day";

            case WEEK -> "week";

            case MONTH -> "month";
        };

        StringBuilder sql =
                new StringBuilder(BASE_SQL);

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

        sql.append("""
                
                GROUP BY bucket_start
                
                ORDER BY bucket_start
                """);

        JdbcClient.StatementSpec statement = jdbc

                .sql(sql.toString())

                .param(
                        "tenantId",
                        query.tenantId()
                )

                .param(
                        "granularity",
                        granularity
                )

                .param(
                        "timezone",
                        query.timezone().getId()
                )

                .param(
                        "fromInclusive",
                        query.fromInclusive()
                                .atOffset(ZoneOffset.UTC)
                )

                .param(
                        "toExclusive",
                        query.toExclusive()
                                .atOffset(ZoneOffset.UTC)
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

                (rs, rowNum) -> new Bucket(

                        rs.getObject(
                                "bucket_start",
                                LocalDate.class
                        ),

                        new BookingStatusSummary(

                                rs.getLong(
                                        "pending_confirmation"
                                ),

                                rs.getLong(
                                        "confirmed"
                                ),

                                rs.getLong(
                                        "completed"
                                ),

                                rs.getLong(
                                        "cancelled"
                                ),

                                rs.getLong(
                                        "no_show"
                                ),

                                rs.getLong(
                                        "expired"
                                )
                        )
                )

        ).list();
    }
}
