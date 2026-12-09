package com.spaflow.dashboard.adapter.out.persistence;

import com.spaflow.dashboard.application.port.out.OperationalDashboardQueryPort;
import com.spaflow.dashboard.domain.model.BookingStatusSummary;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.ZoneOffset;
import java.util.Objects;

@Repository
public class JdbcOperationalDashboardQueryAdapter
        implements OperationalDashboardQueryPort {

    private static final String BASE_SQL = """
            SELECT
            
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
                ) AS expired,
            
                COUNT(*) FILTER (
                    WHERE a.status = 'CONFIRMED'
                      AND a.start_at >= :referenceTime
                ) AS upcoming_bookings
            
            FROM appointments a
            
            WHERE a.tenant_id = :tenantId
            
              AND a.start_at >= :fromInclusive
            
              AND a.start_at < :toExclusive
            """;

    private final JdbcClient jdbc;

    public JdbcOperationalDashboardQueryAdapter(
            JdbcClient jdbc
    ) {

        this.jdbc = Objects.requireNonNull(jdbc);
    }

    @Override
    public Summary summarize(Query query) {

        Objects.requireNonNull(query);

        StringBuilder sql =
                new StringBuilder(BASE_SQL);

        if (query.professionalId() != null) {

            sql.append(
                    """
                            
                              AND a.professional_id = :professionalId
                            """
            );
        }

        if (query.serviceId() != null) {

            sql.append(
                    """
                            
                              AND a.service_id = :serviceId
                            """
            );
        }

        JdbcClient.StatementSpec statement = jdbc
                .sql(sql.toString())

                .param(
                        "tenantId",
                        query.tenantId()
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
                )

                .param(
                        "referenceTime",
                        query.referenceTime()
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
                (rs, rowNum) -> {

                    BookingStatusSummary bookings =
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
                            );

                    return new Summary(

                            bookings,

                            rs.getLong(
                                    "upcoming_bookings"
                            )
                    );
                }
        ).single();
    }
}
