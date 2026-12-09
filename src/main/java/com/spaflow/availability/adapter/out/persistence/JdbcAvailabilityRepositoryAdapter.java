package com.spaflow.availability.adapter.out.persistence;

import com.spaflow.availability.application.port.out.AvailabilityRepositoryPort;
import com.spaflow.availability.domain.model.TimeBlock;
import com.spaflow.availability.domain.model.WeeklyHours;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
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
                hours.start(),
                hours.end()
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
            UUID professionalId
    ) {

        return jdbc.query("""
                        SELECT
                            id,
                            tenant_id,
                            professional_id,
                            day_of_week,
                            start_time,
                            end_time
                        FROM availability_weekly_hours
                        WHERE tenant_id = ?
                          AND professional_id
                              IS NOT DISTINCT FROM CAST(? AS UUID)
                        ORDER BY
                            day_of_week,
                            start_time,
                            id
                        """,
                this::mapWeeklyHours,
                tenantId,
                professionalId
        );
    }

    @Override
    public List<WeeklyHours> hours(
            UUID tenantId,
            UUID professionalId,
            DayOfWeek dayOfWeek
    ) {

        return jdbc.query("""
                        SELECT
                            id,
                            tenant_id,
                            professional_id,
                            day_of_week,
                            start_time,
                            end_time
                        FROM availability_weekly_hours
                        WHERE tenant_id = ?
                          AND professional_id
                              IS NOT DISTINCT FROM CAST(? AS UUID)
                          AND day_of_week = ?
                        ORDER BY start_time, id
                        """,
                this::mapWeeklyHours,
                tenantId,
                professionalId,
                dayOfWeek.getValue()
        );
    }

    @Override
    public Optional<WeeklyHours> findHoursById(
            UUID tenantId,
            UUID hoursId
    ) {

        return jdbc.query("""
                        SELECT
                            id,
                            tenant_id,
                            professional_id,
                            day_of_week,
                            start_time,
                            end_time
                        FROM availability_weekly_hours
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                this::mapWeeklyHours,
                tenantId,
                hoursId
        ).stream().findFirst();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<WeeklyHours> findHoursByIdForUpdate(
            UUID tenantId,
            UUID hoursId
    ) {

        return jdbc.query("""
                        SELECT
                            id,
                            tenant_id,
                            professional_id,
                            day_of_week,
                            start_time,
                            end_time
                        FROM availability_weekly_hours
                        WHERE tenant_id = ?
                          AND id = ?
                        FOR UPDATE
                        """,
                this::mapWeeklyHours,
                tenantId,
                hoursId
        ).stream().findFirst();
    }

    @Override
    public boolean existsOverlappingHours(
            UUID tenantId,
            UUID professionalId,
            DayOfWeek dayOfWeek,
            LocalTime start,
            LocalTime end,
            UUID excludedHoursId
    ) {

        Boolean exists = jdbc.queryForObject("""
                        SELECT EXISTS (
                            SELECT 1
                            FROM availability_weekly_hours
                            WHERE tenant_id = ?
                              AND professional_id
                                  IS NOT DISTINCT FROM CAST(? AS UUID)
                              AND day_of_week = ?
                              AND start_time < ?
                              AND end_time > ?
                              AND id IS DISTINCT FROM CAST(? AS UUID)
                        )
                        """,
                Boolean.class,
                tenantId,
                professionalId,
                dayOfWeek.getValue(),
                end,
                start,
                excludedHoursId
        );

        return Boolean.TRUE.equals(exists);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean updateHours(WeeklyHours hours) {

        int affectedRows = jdbc.update("""
                        UPDATE availability_weekly_hours
                        SET
                            day_of_week = ?,
                            start_time = ?,
                            end_time = ?
                        WHERE tenant_id = ?
                          AND id = ?
                          AND professional_id
                              IS NOT DISTINCT FROM CAST(? AS UUID)
                        """,
                hours.dayOfWeek().getValue(),
                hours.start(),
                hours.end(),
                hours.tenantId(),
                hours.id(),
                hours.professionalId()
        );

        return affectedRows == 1;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean deleteHours(
            UUID tenantId,
            UUID hoursId
    ) {

        int affectedRows = jdbc.update("""
                        DELETE FROM availability_weekly_hours
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                tenantId,
                hoursId
        );

        return affectedRows == 1;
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
                        SELECT
                            id,
                            tenant_id,
                            professional_id,
                            starts_at,
                            ends_at,
                            reason
                        FROM availability_blocks
                        WHERE tenant_id = ?
                          AND cancelled_at IS NULL
                          AND (
                              professional_id IS NULL
                              OR professional_id = CAST(? AS UUID)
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

    private WeeklyHours mapWeeklyHours(
            ResultSet rs,
            int rowNum
    ) throws SQLException {

        return new WeeklyHours(
                rs.getObject("id", UUID.class),
                rs.getObject("tenant_id", UUID.class),
                rs.getObject("professional_id", UUID.class),
                DayOfWeek.of(rs.getInt("day_of_week")),
                rs.getObject("start_time", LocalTime.class),
                rs.getObject("end_time", LocalTime.class)
        );
    }
}
