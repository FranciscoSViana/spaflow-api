package com.spaflow.booking.adapter.out.persistence;

import com.spaflow.booking.application.port.out.BookingExpirationRepositoryPort;
import com.spaflow.booking.application.port.out.ExpiredBookingCandidate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Repository
public class JdbcBookingExpirationRepositoryAdapter implements BookingExpirationRepositoryPort {

    private final JdbcTemplate jdbc;

    public JdbcBookingExpirationRepositoryAdapter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public List<ExpiredBookingCandidate> findDueForUpdate(
            Instant now,
            int limit
    ) {
        if (limit < 1 || limit > 500) {
            throw new IllegalArgumentException(
                    "O tamanho do lote deve estar entre 1 e 500."
            );
        }

        return jdbc.query(
                """
                        SELECT tenant_id, id
                          FROM appointments
                         WHERE status = 'PENDING_CONFIRMATION'
                           AND expires_at <= ?
                         ORDER BY expires_at ASC, id ASC
                         LIMIT ?
                         FOR UPDATE SKIP LOCKED
                        """,
                (rs, rowNum) -> new ExpiredBookingCandidate(
                        rs.getObject("tenant_id", UUID.class),
                        rs.getObject("id", UUID.class)
                ),
                Timestamp.from(now),
                limit
        );
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean expireIfDue(
            UUID tenantId,
            UUID bookingId,
            Instant now
    ) {
        int updatedRows = jdbc.update(
                """
                        UPDATE appointments
                           SET status = 'EXPIRED',
                               updated_at = clock_timestamp()
                         WHERE tenant_id = ?
                           AND id = ?
                           AND status = 'PENDING_CONFIRMATION'
                           AND expires_at <= clock_timestamp()
                        """,
                tenantId,
                bookingId
        );

        return updatedRows == 1;
    }

    @Override
    @Transactional(propagation =  Propagation.MANDATORY)
    public List<ExpiredBookingCandidate> findDueForProfessionalForUpdate(
            UUID tenantId,
            UUID professionalId,
            Instant now,
            int limit
    ) {
        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(professionalId);
        Objects.requireNonNull(now);

        if (limit < 1 || limit > 500) {
            throw new IllegalArgumentException(
                    "O tamanho do lote deve estar entre 1 e 500."
            );
        }

        return jdbc.query(
                """
                        SELECT tenant_id, id
                          FROM appointments
                         WHERE tenant_id = ?
                           AND professional_id = ?
                           AND status = 'PENDING_CONFIRMATION'
                           AND expires_at <= clock_timestamp()
                         ORDER BY expires_at ASC, id ASC
                         LIMIT ?
                         FOR UPDATE SKIP LOCKED
                        """,
                (rs, rowNum) -> new ExpiredBookingCandidate(
                        rs.getObject("tenant_id", UUID.class),
                        rs.getObject("id", UUID.class)
                ),
                tenantId,
                professionalId,
                limit
        );
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public List<ExpiredBookingCandidate> findDueOverlappingForUpdate(
            UUID tenantId,
            UUID professionalId,
            Instant occupiedStart,
            Instant occupiedEnd
    ) {
        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(professionalId);
        Objects.requireNonNull(occupiedStart);
        Objects.requireNonNull(occupiedEnd);

        if (!occupiedStart.isBefore(occupiedEnd)) {
            throw new IllegalArgumentException(
                    "Intervalo de ocupação inválido."
            );
        }

        return jdbc.query(
                """
                        SELECT tenant_id, id
                          FROM appointments
                         WHERE tenant_id = ?
                           AND professional_id = ?
                           AND status = 'PENDING_CONFIRMATION'
                           AND expires_at <= clock_timestamp()
                           AND occupied_start_at < ?
                           AND occupied_end_at > ?
                         ORDER BY expires_at ASC, id ASC
                         FOR UPDATE SKIP LOCKED
                        """,
                (rs, rowNum) -> new ExpiredBookingCandidate(
                        rs.getObject("tenant_id", UUID.class),
                        rs.getObject("id", UUID.class)
                ),
                tenantId,
                professionalId,
                Timestamp.from(occupiedEnd),
                Timestamp.from(occupiedStart)
        );
    }
}
