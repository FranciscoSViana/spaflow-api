package com.spaflow.dashboard.adapter.out.persistence;

import com.spaflow.availability.domain.model.WeeklyHours;
import com.spaflow.dashboard.application.port.out.OccupancyDashboardQueryPort;
import com.spaflow.shared.domain.policy.ScheduleTimePolicy.InstantInterval;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Repository
public class JdbcOccupancyDashboardQueryAdapter
        implements OccupancyDashboardQueryPort {

    private static final String PROFESSIONALS_SQL = """
            SELECT p.id
            FROM professionals p
            WHERE p.tenant_id = :tenantId
              AND p.status = 'ACTIVE'
            """;

    private static final String HOURS_SQL = """
            SELECT
                h.id,
                h.tenant_id,
                h.professional_id,
                h.day_of_week,
                h.start_time,
                h.end_time
            FROM availability_weekly_hours h
            WHERE h.tenant_id = :tenantId
              AND (
                  h.professional_id IS NULL
                  OR EXISTS (
                      SELECT 1
                      FROM professionals p
                      WHERE p.tenant_id = h.tenant_id
                        AND p.id = h.professional_id
                        AND p.status = 'ACTIVE'
                  )
              )
            """;

    private static final String BLOCKS_SQL = """
            SELECT
                b.professional_id,
                b.starts_at,
                b.ends_at
            FROM availability_blocks b
            WHERE b.tenant_id = :tenantId
              AND b.cancelled_at IS NULL
              AND b.starts_at < :toExclusive
              AND b.ends_at > :fromInclusive
              AND (
                  b.professional_id IS NULL
                  OR EXISTS (
                      SELECT 1
                      FROM professionals p
                      WHERE p.tenant_id = b.tenant_id
                        AND p.id = b.professional_id
                        AND p.status = 'ACTIVE'
                  )
              )
            """;

    private static final String BOOKINGS_SQL = """
            SELECT
                a.professional_id,
                a.occupied_start_at,
                a.occupied_end_at,
                a.status
            FROM appointments a
            JOIN professionals p
              ON p.tenant_id = a.tenant_id
             AND p.id = a.professional_id
            WHERE a.tenant_id = :tenantId
              AND p.status = 'ACTIVE'
              AND a.occupied_start_at < :toExclusive
              AND a.occupied_end_at > :fromInclusive
              AND (
                  a.status IN ('CONFIRMED', 'COMPLETED')
                  OR (
                      a.status = 'PENDING_CONFIRMATION'
                      AND a.expires_at > :referenceTime
                  )
              )
            """;

    private final JdbcClient jdbc;

    public JdbcOccupancyDashboardQueryAdapter(
            JdbcClient jdbc
    ) {

        this.jdbc = Objects.requireNonNull(jdbc);
    }

    @Override
    public Snapshot load(Query query) {

        Objects.requireNonNull(query);

        List<UUID> professionals =
                findProfessionals(query);

        if (professionals.isEmpty()) {

            return new Snapshot(

                    List.of(),

                    List.of(),

                    List.of(),

                    List.of()
            );
        }

        return new Snapshot(

                professionals,

                findWeeklyHours(query),

                findBlocks(query),

                findBookings(query)
        );
    }

    private List<UUID> findProfessionals(
            Query query
    ) {

        String sql = PROFESSIONALS_SQL;

        if (query.professionalId() != null) {

            sql += " AND p.id = :professionalId";
        }

        sql += " ORDER BY p.id";

        return bindProfessional(
                jdbc.sql(sql)
                        .param("tenantId", query.tenantId()),
                query
        )

                .query(
                        (rs, rowNum) ->
                                rs.getObject(
                                        "id",
                                        UUID.class
                                )
                )

                .list();
    }

    private List<WeeklyHours> findWeeklyHours(
            Query query
    ) {

        String sql = HOURS_SQL;

        if (query.professionalId() != null) {

            sql += """
                     AND (
                         h.professional_id IS NULL
                         OR h.professional_id = :professionalId
                     )
                    """;
        }

        return bindProfessional(
                jdbc.sql(sql)
                        .param("tenantId", query.tenantId()),
                query
        )

                .query(
                        (rs, rowNum) -> new WeeklyHours(

                                rs.getObject(
                                        "id",
                                        UUID.class
                                ),

                                rs.getObject(
                                        "tenant_id",
                                        UUID.class
                                ),

                                rs.getObject(
                                        "professional_id",
                                        UUID.class
                                ),

                                DayOfWeek.of(
                                        rs.getInt("day_of_week")
                                ),

                                rs.getObject(
                                        "start_time",
                                        LocalTime.class
                                ),

                                rs.getObject(
                                        "end_time",
                                        LocalTime.class
                                )
                        )
                )

                .list();
    }

    private List<ScopedInterval> findBlocks(
            Query query
    ) {

        String sql = BLOCKS_SQL;

        if (query.professionalId() != null) {

            sql += """
                     AND (
                         b.professional_id IS NULL
                         OR b.professional_id = :professionalId
                     )
                    """;
        }

        return bindProfessional(
                bindPeriod(jdbc.sql(sql), query),
                query
        )

                .query(
                        (rs, rowNum) -> new ScopedInterval(

                                rs.getObject(
                                        "professional_id",
                                        UUID.class
                                ),

                                new InstantInterval(

                                        rs.getTimestamp("starts_at")
                                                .toInstant(),

                                        rs.getTimestamp("ends_at")
                                                .toInstant()
                                )
                        )
                )

                .list();
    }

    private List<BookingInterval> findBookings(
            Query query
    ) {

        String sql = BOOKINGS_SQL;

        if (query.professionalId() != null) {

            sql += """
                     AND a.professional_id = :professionalId
                    """;
        }

        return bindProfessional(
                bindPeriod(jdbc.sql(sql), query),
                query
        )

                .param(
                        "referenceTime",
                        query.referenceTime()
                                .atOffset(ZoneOffset.UTC)
                )

                .query(
                        (rs, rowNum) -> new BookingInterval(

                                rs.getObject(
                                        "professional_id",
                                        UUID.class
                                ),

                                new InstantInterval(

                                        rs.getTimestamp(
                                                "occupied_start_at"
                                        ).toInstant(),

                                        rs.getTimestamp(
                                                "occupied_end_at"
                                        ).toInstant()
                                ),

                                "COMPLETED".equals(
                                        rs.getString("status")
                                )
                        )
                )

                .list();
    }

    private JdbcClient.StatementSpec bindPeriod(

            JdbcClient.StatementSpec statement,

            Query query

    ) {

        return statement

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
                );
    }

    private JdbcClient.StatementSpec bindProfessional(

            JdbcClient.StatementSpec statement,

            Query query

    ) {

        if (query.professionalId() != null) {

            statement.param(
                    "professionalId",
                    query.professionalId()
            );
        }

        return statement;
    }
}
