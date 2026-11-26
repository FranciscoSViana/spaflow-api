package com.spaflow.booking.adapter.out.persistence;

import com.spaflow.booking.application.port.out.BookingHistoryRepositoryPort;
import com.spaflow.booking.domain.model.BookingActorType;
import com.spaflow.booking.domain.model.BookingStatus;
import com.spaflow.booking.domain.model.BookingStatusHistory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.UUID;

@Repository
public class JdbcBookingHistoryRepositoryAdapter implements BookingHistoryRepositoryPort {

    private final JdbcTemplate jdbc;

    public JdbcBookingHistoryRepositoryAdapter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void save(BookingStatusHistory history) {
        jdbc.update(
                """
                        INSERT INTO appointment_status_history (
                            id,
                            tenant_id,
                            appointment_id,
                            previous_status,
                            new_status,
                            changed_by,
                            reason,
                            changed_at,
                            actor_type,
                            actor_customer_id
                        )
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                history.id(),
                history.tenantId(),
                history.bookingId(),
                history.previousStatus() == null
                        ? null
                        : history.previousStatus().name(),
                history.newStatus().name(),
                history.changedBy(),
                history.reason(),
                Timestamp.from(history.changedAt()),
                history.actorType().name(),
                history.actorCustomerId()
        );
    }

    @Override
    public List<BookingStatusHistory> findByBookingId(
            UUID tenantId,
            UUID bookingId
    ) {
        return jdbc.query(
                """
                        SELECT
                            id,
                            tenant_id,
                            appointment_id,
                            previous_status,
                            new_status,
                            changed_by,
                            reason,
                            changed_at,
                            actor_type,
                            actor_customer_id
                        FROM appointment_status_history
                        WHERE tenant_id = ?
                          AND appointment_id = ?
                        ORDER BY changed_at ASC, id ASC
                        """,
                this::mapHistory,
                tenantId,
                bookingId
        );
    }

    private BookingStatusHistory mapHistory(
            ResultSet rs,
            int rowNum
    ) throws SQLException {

        String previousStatus =
                rs.getString("previous_status");

        return new BookingStatusHistory(
                rs.getObject("id", UUID.class),
                rs.getObject("tenant_id", UUID.class),
                rs.getObject("appointment_id", UUID.class),

                previousStatus == null
                        ? null
                        : BookingStatus.valueOf(previousStatus),

                BookingStatus.valueOf(
                        rs.getString("new_status")
                ),

                rs.getObject("changed_by", UUID.class),
                rs.getString("reason"),
                rs.getTimestamp("changed_at").toInstant(),

                BookingActorType.valueOf(
                        rs.getString("actor_type")
                ),

                rs.getObject(
                        "actor_customer_id",
                        UUID.class
                )
        );
    }
}
