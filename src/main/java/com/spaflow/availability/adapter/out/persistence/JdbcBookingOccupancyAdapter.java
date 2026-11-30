package com.spaflow.availability.adapter.out.persistence;

import com.spaflow.availability.application.port.out.BookingOccupancyPort;
import com.spaflow.availability.domain.model.OccupiedInterval;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Repository
public class JdbcBookingOccupancyAdapter implements BookingOccupancyPort {

    private final JdbcTemplate jdbcTemplate;

    public JdbcBookingOccupancyAdapter(
            JdbcTemplate jdbcTemplate
    ) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public List<OccupiedInterval> findOccupiedIntervals(
            UUID tenantId,
            UUID professionalId,
            Instant from,
            Instant to
    ) {

        return queryOccupiedIntervals(
                tenantId,
                professionalId,
                from,
                to,
                null,
                false
        );
    }

    @Override
    public List<OccupiedInterval> findOccupiedIntervalsExcluding(
            UUID tenantId,
            UUID professionalId,
            Instant from,
            Instant to,
            UUID excludedBookingId
    ) {

        Objects.requireNonNull(
                excludedBookingId,
                "Agendamento excluído obrigatório."
        );

        return queryOccupiedIntervals(
                tenantId,
                professionalId,
                from,
                to,
                excludedBookingId,
                false
        );
    }

    @Override
    public List<OccupiedInterval> findPhysicalOccupiedIntervals(
            UUID tenantId,
            UUID professionalId,
            Instant from,
            Instant to,
            UUID excludedBookingId
    ) {

        return queryOccupiedIntervals(
                tenantId,
                professionalId,
                from,
                to,
                excludedBookingId,
                true
        );
    }

    private List<OccupiedInterval> queryOccupiedIntervals(
            UUID tenantId,
            UUID professionalId,
            Instant from,
            Instant to,
            UUID excludedBookingId,
            boolean physical
    ) {

        Objects.requireNonNull(
                tenantId,
                "Tenant obrigatório."
        );

        Objects.requireNonNull(
                professionalId,
                "Profissional obrigatório."
        );

        Objects.requireNonNull(
                from,
                "Início obrigatório."
        );

        Objects.requireNonNull(
                to,
                "Fim obrigatório."
        );

        if (!from.isBefore(to)) {

            throw new IllegalArgumentException(
                    "Intervalo de consulta inválido."
            );
        }

        String occupancyPredicate = physical
                ? """
                AND status IN (
                    'PENDING_CONFIRMATION',
                    'CONFIRMED',
                    'COMPLETED'
                )
                """
                : """
                AND (
                    status IN ('CONFIRMED', 'COMPLETED')
                    OR (
                        status = 'PENDING_CONFIRMATION'
                        AND expires_at > statement_timestamp()
                    )
                )
                """;

        String sql = """
                SELECT
                    occupied_start_at,
                    occupied_end_at
                FROM appointments
                WHERE tenant_id = ?
                  AND professional_id = ?
                """
                + occupancyPredicate
                + """
                AND occupied_start_at < ?
                AND occupied_end_at > ?
                """;

        if (excludedBookingId != null) {

            sql += " AND id <> ?";
        }

        sql += " ORDER BY occupied_start_at ASC";

        Object[] parameters = excludedBookingId == null
                ? new Object[]{
                tenantId,
                professionalId,
                Timestamp.from(to),
                Timestamp.from(from)
        }
                : new Object[]{
                tenantId,
                professionalId,
                Timestamp.from(to),
                Timestamp.from(from),
                excludedBookingId
        };

        return jdbcTemplate.query(
                sql,
                (rs, rowNum) -> new OccupiedInterval(
                        rs.getTimestamp("occupied_start_at")
                                .toInstant(),
                        rs.getTimestamp("occupied_end_at")
                                .toInstant()
                ),
                parameters
        );
    }
}
