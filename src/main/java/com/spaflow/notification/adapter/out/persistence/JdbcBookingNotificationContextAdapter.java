package com.spaflow.notification.adapter.out.persistence;

import com.spaflow.notification.application.port.out.BookingNotificationContextPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcBookingNotificationContextAdapter
        implements BookingNotificationContextPort {

    private static final String FIND_BY_ID_SQL = """
            SELECT
                a.tenant_id,
                a.id AS booking_id,
                a.schedule_revision,
                a.status AS booking_status,
                COALESCE(ts.public_name, t.name) AS tenant_name,
                t.timezone,
                c.full_name AS customer_name,
                c.email AS customer_email,
                c.phone AS customer_phone,
                a.service_name_snapshot AS service_name,
                p.full_name AS professional_name,
                a.start_at,
                a.end_at,
                a.expires_at
            FROM appointments a
            INNER JOIN tenants t
                ON t.id = a.tenant_id
            LEFT JOIN tenant_settings ts
                ON ts.tenant_id = a.tenant_id
            INNER JOIN customers c
                ON c.tenant_id = a.tenant_id
                AND c.id = a.customer_id
            INNER JOIN professionals p
                ON p.tenant_id = a.tenant_id
                AND p.id = a.professional_id
            WHERE a.tenant_id = ?
                AND a.id = ?
            """;

    private final JdbcTemplate jdbc;

    public JdbcBookingNotificationContextAdapter(
            JdbcTemplate jdbc
    ) {
        this.jdbc = Objects.requireNonNull(jdbc);
    }

    @Override
    public Optional<BookingContext> findById(
            UUID tenantId,
            UUID bookingId
    ) {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(bookingId);

        return jdbc.query(
                FIND_BY_ID_SQL,
                this::mapContext,
                tenantId,
                bookingId
        ).stream().findFirst();
    }

    private BookingContext mapContext(
            ResultSet rs,
            int rowNum
    ) throws SQLException {

        return new BookingContext(
                rs.getObject("tenant_id", UUID.class),
                rs.getObject("booking_id", UUID.class),
                rs.getLong("schedule_revision"),
                rs.getString("booking_status"),
                rs.getString("tenant_name"),
                rs.getString("customer_name"),
                rs.getString("customer_email"),
                rs.getString("customer_phone"),
                rs.getString("service_name"),
                rs.getString("professional_name"),
                ZoneId.of(rs.getString("timezone")),
                readInstant(rs, "start_at"),
                readInstant(rs, "end_at"),
                readInstant(rs, "expires_at")
        );
    }

    private Instant readInstant(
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
