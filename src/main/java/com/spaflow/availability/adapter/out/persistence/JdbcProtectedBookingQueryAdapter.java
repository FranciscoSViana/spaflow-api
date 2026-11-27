package com.spaflow.availability.adapter.out.persistence;

import com.spaflow.availability.application.port.out.ProtectedBookingQueryPort;
import com.spaflow.availability.domain.model.ProtectedBooking;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Repository
public class JdbcProtectedBookingQueryAdapter implements ProtectedBookingQueryPort {

    private final JdbcTemplate jdbc;

    public JdbcProtectedBookingQueryAdapter(
            JdbcTemplate jdbc
    ) {
        this.jdbc = jdbc;
    }

    @Override
    public List<ProtectedBooking> findActiveBookings(
            UUID tenantId,
            UUID professionalId,
            Instant referenceTime
    ) {

        Objects.requireNonNull(
                tenantId,
                "Tenant obrigatório."
        );

        Objects.requireNonNull(
                referenceTime,
                "Data de referência obrigatória."
        );

        StringBuilder sql = new StringBuilder("""
                SELECT
                    id,
                    tenant_id,
                    professional_id,
                    occupied_start_at,
                    occupied_end_at
                FROM appointments
                WHERE tenant_id = ?
                  AND status IN (
                      'PENDING_CONFIRMATION',
                      'CONFIRMED'
                  )
                  AND occupied_end_at > ?
                """);

        List<Object> parameters = new ArrayList<>();

        parameters.add(tenantId);

        parameters.add(
                Timestamp.from(referenceTime)
        );

        if (professionalId != null) {

            sql.append("""
                      AND professional_id = ?
                    """);

            parameters.add(professionalId);
        }

        sql.append("""
                 ORDER BY occupied_start_at ASC, id ASC
                """);

        return jdbc.query(
                sql.toString(),
                (rs, rowNum) -> new ProtectedBooking(
                        rs.getObject("id", UUID.class),
                        rs.getObject("tenant_id", UUID.class),
                        rs.getObject("professional_id", UUID.class),
                        rs.getTimestamp("occupied_start_at")
                                .toInstant(),
                        rs.getTimestamp("occupied_end_at")
                                .toInstant()
                ),
                parameters.toArray()
        );
    }
}
