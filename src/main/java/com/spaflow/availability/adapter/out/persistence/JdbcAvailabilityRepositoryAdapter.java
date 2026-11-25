package com.spaflow.availability.adapter.out.persistence;

import com.spaflow.availability.application.port.out.AvailabilityRepositoryPort;
import com.spaflow.availability.domain.model.TimeBlock;
import com.spaflow.availability.domain.model.WeeklyHours;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Time;
import java.sql.Timestamp;
import java.time.DayOfWeek;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Repository
public class JdbcAvailabilityRepositoryAdapter implements AvailabilityRepositoryPort {

    private final JdbcTemplate jdbc;

    public JdbcAvailabilityRepositoryAdapter(
            JdbcTemplate jdbc
    ) {
        this.jdbc = jdbc;
    }

    @Override
    public void saveHours(WeeklyHours hours) {

        jdbc.update(
                """
                        INSERT INTO availability_weekly_hours (
                            id,
                            tenant_id,
                            professional_id,
                            day_of_week,
                            start_time,
                            end_time
                        )
                        VALUES (?, ?, ?, ?, ?, ?)
                        """,
                hours.id(),
                hours.tenantId(),
                hours.professionalId(),
                hours.dayOfWeek().getValue(),
                Time.valueOf(hours.start()),
                Time.valueOf(hours.end())
        );
    }

    @Override
    public void saveBlock(TimeBlock block) {

        jdbc.update(
                """
                        INSERT INTO availability_blocks (
                            id,
                            tenant_id,
                            professional_id,
                            starts_at,
                            ends_at,
                            reason
                        )
                        VALUES (?, ?, ?, ?, ?, ?)
                        """,
                block.id(),
                block.tenantId(),
                block.professionalId(),
                Timestamp.from(block.start()),
                Timestamp.from(block.end()),
                block.reason()
        );
    }

    @Override
    public List<WeeklyHours> hours(
            UUID tenantId,
            UUID professionalId,
            DayOfWeek dayOfWeek
    ) {

        return jdbc.query(
                """
                        SELECT *
                        FROM availability_weekly_hours
                        WHERE tenant_id = ?
                          AND professional_id IS NOT DISTINCT FROM ?
                          AND day_of_week = ?
                        ORDER BY start_time
                        """,
                (rs, rowNum) -> new WeeklyHours(
                        rs.getObject("id", UUID.class),
                        rs.getObject("tenant_id", UUID.class),
                        rs.getObject("professional_id", UUID.class),
                        DayOfWeek.of(rs.getInt("day_of_week")),
                        rs.getTime("start_time").toLocalTime(),
                        rs.getTime("end_time").toLocalTime()
                ),
                tenantId,
                professionalId,
                dayOfWeek.getValue()
        );
    }

    @Override
    public List<TimeBlock> blocks(
            UUID tenantId,
            UUID professionalId,
            Instant from,
            Instant to
    ) {

        return jdbc.query(
                """
                        SELECT *
                        FROM availability_blocks
                        WHERE tenant_id = ?
                          AND (
                               professional_id IS NULL
                               OR (
                                   ? IS NOT NULL
                                   AND professional_id = ?
                               )
                          )
                          AND starts_at < ?
                          AND ends_at > ?
                        ORDER BY starts_at
                        """,
                (rs, rowNum) -> new TimeBlock(
                        rs.getObject("id", UUID.class),
                        rs.getObject("tenant_id", UUID.class),
                        rs.getObject("professional_id", UUID.class),
                        rs.getTimestamp("starts_at").toInstant(),
                        rs.getTimestamp("ends_at").toInstant(),
                        rs.getString("reason")
                ),
                tenantId,
                professionalId,
                professionalId,
                Timestamp.from(to),
                Timestamp.from(from)
        );
    }

    @Override
    public boolean professionalBelongsToTenant(
            UUID tenantId,
            UUID professionalId
    ) {

        Boolean exists = jdbc.queryForObject(
                """
                        SELECT EXISTS (
                            SELECT 1
                            FROM professionals
                            WHERE tenant_id = ?
                              AND id = ?
                        )
                        """,
                Boolean.class,
                tenantId,
                professionalId
        );

        return Boolean.TRUE.equals(exists);
    }
}
