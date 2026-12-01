package com.spaflow.booking.adapter.out.persistence;

import com.spaflow.booking.application.port.out.BookingExpirationRepositoryPort;
import com.spaflow.booking.application.port.out.ExpiredBookingCandidate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcBookingExpirationRepositoryAdapter implements BookingExpirationRepositoryPort {

    private static final int MAX_BATCH_SIZE = 500;

    private final JdbcTemplate jdbc;

    public JdbcBookingExpirationRepositoryAdapter(
            JdbcTemplate jdbc
    ) {
        this.jdbc = Objects.requireNonNull(jdbc);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public List<ExpiredBookingCandidate> findDueForUpdate(
            int limit
    ) {

        validateBatchSize(limit);

        return jdbc.query(
                """
                        SELECT tenant_id, id
                          FROM appointments
                         WHERE status = 'PENDING_CONFIRMATION'
                           AND expires_at <= statement_timestamp()
                         ORDER BY expires_at ASC, id ASC
                         LIMIT ?
                         FOR UPDATE SKIP LOCKED
                        """,
                (rs, rowNum) -> new ExpiredBookingCandidate(
                        rs.getObject("tenant_id", UUID.class),
                        rs.getObject("id", UUID.class)
                ),
                limit
        );
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<Instant> expireIfDue(
            UUID tenantId,
            UUID bookingId
    ) {

        Objects.requireNonNull(
                tenantId,
                "Tenant obrigatório."
        );

        Objects.requireNonNull(
                bookingId,
                "Agendamento obrigatório."
        );

        return jdbc.query(
                """
                        UPDATE appointments
                           SET status = 'EXPIRED',
                               updated_at = clock_timestamp()
                         WHERE tenant_id = ?
                           AND id = ?
                           AND status = 'PENDING_CONFIRMATION'
                           AND expires_at <= clock_timestamp()
                        RETURNING updated_at
                        """,
                (rs, rowNum) -> rs.getObject(
                        "updated_at",
                        OffsetDateTime.class
                ).toInstant(),
                tenantId,
                bookingId
        ).stream().findFirst();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public List<ExpiredBookingCandidate>
    findDueForProfessionalForUpdate(
            UUID tenantId,
            UUID professionalId,
            int limit
    ) {

        Objects.requireNonNull(
                tenantId,
                "Tenant obrigatório."
        );

        Objects.requireNonNull(
                professionalId,
                "Profissional obrigatório."
        );

        validateBatchSize(limit);

        return jdbc.query(
                """
                        SELECT tenant_id, id
                          FROM appointments
                         WHERE tenant_id = ?
                           AND professional_id = ?
                           AND status = 'PENDING_CONFIRMATION'
                           AND expires_at <= statement_timestamp()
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
    public List<ExpiredBookingCandidate>
    findDueOverlappingForUpdate(
            UUID tenantId,
            UUID professionalId,
            Instant occupiedStart,
            Instant occupiedEnd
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
                occupiedStart,
                "Início da ocupação obrigatório."
        );

        Objects.requireNonNull(
                occupiedEnd,
                "Fim da ocupação obrigatório."
        );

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
                         FOR UPDATE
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

    private void validateBatchSize(int limit) {

        if (limit < 1 || limit > MAX_BATCH_SIZE) {

            throw new IllegalArgumentException(
                    "O tamanho do lote deve estar entre 1 e 500."
            );
        }
    }
}
