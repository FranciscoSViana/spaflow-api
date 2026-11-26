package com.spaflow.booking.adapter.out.persistence;

import com.spaflow.booking.application.port.out.BookingRescheduleHistoryRepositoryPort;
import com.spaflow.booking.domain.model.BookingActorType;
import com.spaflow.booking.domain.model.BookingRescheduleHistory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

@Repository
public class JdbcBookingRescheduleHistoryRepositoryAdapter implements BookingRescheduleHistoryRepositoryPort {

    private final JdbcTemplate jdbcTemplate;

    public JdbcBookingRescheduleHistoryRepositoryAdapter(JdbcTemplate jdbcTemplate) {

        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void save(BookingRescheduleHistory history) {

        String sql = """
                INSERT INTO appointment_reschedule_history (
                    id,
                    tenant_id,
                    appointment_id,
                    previous_start_at,
                    previous_end_at,
                    new_start_at,
                    new_end_at,
                    changed_by,
                    reason,
                    changed_at,
                    actor_type,
                    actor_customer_id
                )
                VALUES (
                    ?, ?, ?, ?, ?, ?,
                    ?, ?, ?, ?, ?, ?
                )
                """;

        jdbcTemplate.update(
                sql,
                history.id(),
                history.tenantId(),
                history.bookingId(),
                toOffsetDateTime(history.previousStartAt()),
                toOffsetDateTime(history.previousEndAt()),
                toOffsetDateTime(history.newStartAt()),
                toOffsetDateTime(history.newEndAt()),
                history.changedBy(),
                history.reason(),
                toOffsetDateTime(history.changedAt()),
                history.actorType().name(),
                history.actorCustomerId()
        );
    }

    @Override
    public List<BookingRescheduleHistory> findByBookingId(
            UUID tenantId,
            UUID bookingId
    ) {

        String sql = """
                SELECT
                    id,
                    tenant_id,
                    appointment_id,
                    previous_start_at,
                    previous_end_at,
                    new_start_at,
                    new_end_at,
                    changed_by,
                    reason,
                    changed_at,
                    actor_type,
                    actor_customer_id
                FROM appointment_reschedule_history
                WHERE tenant_id = ?
                  AND appointment_id = ?
                ORDER BY changed_at ASC, id ASC
                """;

        return jdbcTemplate.query(
                sql,
                this::mapHistory,
                tenantId,
                bookingId
        );
    }

    @Override
    public long countByBookingId(
            UUID tenantId,
            UUID bookingId
    ) {

        Long count = jdbcTemplate.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM appointment_reschedule_history
                        WHERE tenant_id = ?
                          AND appointment_id = ?
                        """,
                Long.class,
                tenantId,
                bookingId
        );

        return count == null ? 0L : count;
    }

    private BookingRescheduleHistory mapHistory(
            ResultSet rs,
            int rowNum
    ) throws SQLException {

        return new BookingRescheduleHistory(
                rs.getObject("id", UUID.class),
                rs.getObject("tenant_id", UUID.class),
                rs.getObject("appointment_id", UUID.class),
                readInstant(rs, "previous_start_at"),
                readInstant(rs, "previous_end_at"),
                readInstant(rs, "new_start_at"),
                readInstant(rs, "new_end_at"),
                rs.getObject("changed_by", UUID.class),
                rs.getString("reason"),
                readInstant(rs, "changed_at"),
                BookingActorType.valueOf(
                        rs.getString("actor_type")
                ),
                rs.getObject(
                        "actor_customer_id",
                        UUID.class
                )
        );
    }

    private static OffsetDateTime toOffsetDateTime(
            Instant instant
    ) {

        return instant == null
                ? null
                : instant.atOffset(ZoneOffset.UTC);
    }

    private static Instant readInstant(
            ResultSet rs,
            String column
    ) throws SQLException {

        OffsetDateTime value = rs.getObject(
                column,
                OffsetDateTime.class
        );

        return value == null
                ? null
                : value.toInstant();
    }
}
