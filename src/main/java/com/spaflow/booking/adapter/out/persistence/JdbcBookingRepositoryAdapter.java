package com.spaflow.booking.adapter.out.persistence;

import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.application.port.out.ServiceSnapshot;
import com.spaflow.booking.domain.exception.BookingConflictException;
import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.domain.model.BookingStatus;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.*;

@Repository
public class JdbcBookingRepositoryAdapter implements BookingRepositoryPort {

    private final JdbcTemplate jdbc;

    public JdbcBookingRepositoryAdapter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Booking save(Booking booking) {
        try {
            jdbc.update(
                    """
                            INSERT INTO appointments (
                                 id,
                                 tenant_id,
                                 customer_id,
                                 professional_id,
                                 service_id,
                                 start_at,
                                 end_at,
                                 occupied_start_at,
                                 occupied_end_at,
                                 status,
                                 service_name_snapshot,
                                 duration_minutes_snapshot,
                                 buffer_before_minutes_snapshot,
                                 buffer_after_minutes_snapshot,
                                 price_snapshot,
                                 customer_message,
                                 expires_at,
                                 created_at,
                                 updated_at,
                                 schedule_revision
                             )
                             VALUES (
                                 ?, ?, ?, ?, ?,
                                 ?, ?, ?, ?, ?,
                                 ?, ?, ?, ?, ?,
                                 ?, ?, ?, ?, ?
                             )
                            """,
                    booking.id(),
                    booking.tenantId(),
                    booking.customerId(),
                    booking.professionalId(),
                    booking.serviceId(),
                    Timestamp.from(booking.start()),
                    Timestamp.from(booking.end()),
                    Timestamp.from(booking.occupiedStart()),
                    Timestamp.from(booking.occupiedEnd()),
                    booking.status().name(),
                    booking.serviceNameSnapshot(),
                    booking.durationMinutesSnapshot(),
                    booking.bufferBeforeMinutesSnapshot(),
                    booking.bufferAfterMinutesSnapshot(),
                    booking.priceSnapshot(),
                    booking.customerMessage(),
                    booking.expiresAt() == null
                            ? null
                            : Timestamp.from(booking.expiresAt()),
                    Timestamp.from(booking.createdAt()),
                    Timestamp.from(booking.updatedAt()),
                    booking.scheduleRevision()
            );

            return booking;

        } catch (DataIntegrityViolationException exception) {
            if (hasSqlState(exception, "23P01")) {
                throw new BookingConflictException(
                        "O profissional já possui um agendamento nesse intervalo.",
                        exception
                );
            }

            throw exception;
        }
    }

    @Override
    public Optional<Booking> findById(
            UUID tenantId,
            UUID bookingId
    ) {
        return jdbc.query(
                """
                        SELECT *
                        FROM appointments
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                this::mapBooking,
                tenantId,
                bookingId
        ).stream().findFirst();
    }

    @Override
    public boolean customerExists(
            UUID tenantId,
            UUID customerId
    ) {
        Boolean exists = jdbc.queryForObject(
                """
                        SELECT EXISTS (
                            SELECT 1
                            FROM customers
                            WHERE tenant_id = ?
                              AND id = ?
                        )
                        """,
                Boolean.class,
                tenantId,
                customerId
        );

        return Boolean.TRUE.equals(exists);
    }

    @Override
    public Optional<ServiceSnapshot> findServiceSnapshot(
            UUID tenantId,
            UUID professionalId,
            UUID serviceId
    ) {
        return jdbc.query(
                """
                        SELECT
                            s.id,
                            s.name,
                        
                            COALESCE(
                                ps.custom_duration_minutes,
                                s.duration_minutes
                            ) AS duration_minutes,
                        
                            s.buffer_before_minutes,
                            s.buffer_after_minutes,
                        
                            COALESCE(
                                ps.custom_price,
                                s.price
                            ) AS price
                        
                        FROM spa_services s
                        
                        INNER JOIN professional_services ps
                            ON ps.tenant_id = s.tenant_id
                           AND ps.service_id = s.id
                        
                        INNER JOIN professionals p
                            ON p.tenant_id = ps.tenant_id
                           AND p.id = ps.professional_id
                        
                        WHERE s.tenant_id = ?
                          AND s.id = ?
                          AND p.id = ?
                          AND s.status = 'ACTIVE'
                          AND p.status = 'ACTIVE'
                        """,
                (rs, rowNum) -> new ServiceSnapshot(
                        rs.getObject("id", UUID.class),
                        rs.getString("name"),
                        rs.getInt("duration_minutes"),
                        rs.getInt("buffer_before_minutes"),
                        rs.getInt("buffer_after_minutes"),
                        rs.getBigDecimal("price")
                ),
                tenantId,
                serviceId,
                professionalId
        ).stream().findFirst();
    }

    @Override
    public List<Booking> findAll(
            UUID tenantId,
            UUID customerId,
            UUID professionalId,
            BookingStatus status,
            Instant from,
            Instant to
    ) {
        StringBuilder sql = new StringBuilder("""
                SELECT *
                FROM appointments
                WHERE tenant_id = ?
                """);

        List<Object> params = new ArrayList<>();
        params.add(tenantId);

        if (customerId != null) {
            sql.append(" AND customer_id = ?");
            params.add(customerId);
        }

        if (professionalId != null) {
            sql.append(" AND professional_id = ?");
            params.add(professionalId);
        }

        if (status != null) {
            sql.append(" AND status = ?");
            params.add(status.name());
        }

        if (from != null) {
            sql.append(" AND end_at > ?");
            params.add(Timestamp.from(from));
        }

        if (to != null) {
            sql.append(" AND start_at < ?");
            params.add(Timestamp.from(to));
        }

        sql.append(" ORDER BY start_at ASC, id ASC");

        return jdbc.query(
                sql.toString(),
                this::mapBooking,
                params.toArray()
        );
    }

    @Override
    public boolean updateStatusIfCurrent(
            UUID tenantId,
            UUID bookingId,
            BookingStatus expectedStatus,
            BookingStatus newStatus,
            Instant updatedAt
    ) {
        int updatedRows = jdbc.update(
                """
                        UPDATE appointments
                           SET status = ?,
                               updated_at = ?
                         WHERE tenant_id = ?
                           AND id = ?
                           AND status = ?
                        """,
                newStatus.name(),
                Timestamp.from(updatedAt),
                tenantId,
                bookingId,
                expectedStatus.name()
        );

        return updatedRows == 1;
    }

    @Override
    public boolean updateScheduleIfCurrent(
            UUID tenantId,
            UUID bookingId,
            BookingStatus expectedStatus,
            Instant expectedStart,
            Instant expectedUpdatedAt,
            long expectedScheduleRevision,
            Instant newStart,
            Instant newEnd,
            Instant newOccupiedStart,
            Instant newOccupiedEnd,
            Instant updatedAt
    ) {

        if (expectedScheduleRevision < 0) {
            throw new IllegalArgumentException(
                    "A revisão esperada não pode ser negativa."
            );
        }

        try {

            int updatedRows = jdbc.update(
                    """
                            UPDATE appointments
                               SET start_at = ?,
                                   end_at = ?,
                                   occupied_start_at = ?,
                                   occupied_end_at = ?,
                                   updated_at = ?,
                                   schedule_revision = schedule_revision + 1
                             WHERE tenant_id = ?
                               AND id = ?
                               AND status = ?
                               AND start_at = ?
                               AND updated_at = ?
                               AND schedule_revision = ?
                               AND (
                                   status <> 'PENDING_CONFIRMATION'
                                   OR expires_at > clock_timestamp()
                               )
                            """,
                    Timestamp.from(newStart),
                    Timestamp.from(newEnd),
                    Timestamp.from(newOccupiedStart),
                    Timestamp.from(newOccupiedEnd),
                    Timestamp.from(updatedAt),
                    tenantId,
                    bookingId,
                    expectedStatus.name(),
                    Timestamp.from(expectedStart),
                    Timestamp.from(expectedUpdatedAt),
                    expectedScheduleRevision
            );

            return updatedRows == 1;

        } catch (DataIntegrityViolationException exception) {

            if (hasSqlState(exception, "23P01")) {

                throw new BookingConflictException(
                        "O profissional já possui um agendamento nesse intervalo.",
                        exception
                );
            }

            throw exception;
        }
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<Instant> confirmPendingIfNotExpired(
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
                        WITH transition_time AS MATERIALIZED (
                            SELECT clock_timestamp() AS occurred_at
                        )
                        UPDATE appointments AS a
                           SET status = 'CONFIRMED',
                               updated_at = t.occurred_at
                          FROM transition_time AS t
                         WHERE a.tenant_id = ?
                           AND a.id = ?
                           AND a.status = 'PENDING_CONFIRMATION'
                           AND a.expires_at > t.occurred_at
                           AND a.start_at > t.occurred_at
                        RETURNING a.updated_at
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
    public Optional<Instant> cancelIfAllowed(
            UUID tenantId,
            UUID bookingId,
            BookingStatus expectedStatus,
            int minimumCancellationNoticeHours
    ) {

        Objects.requireNonNull(
                tenantId,
                "Tenant obrigatório."
        );

        Objects.requireNonNull(
                bookingId,
                "Agendamento obrigatório."
        );

        Objects.requireNonNull(
                expectedStatus,
                "Status esperado obrigatório."
        );

        if (!expectedStatus.canCancel()) {

            throw new IllegalArgumentException(
                    "Status inválido para cancelamento."
            );
        }

        if (minimumCancellationNoticeHours < 0) {

            throw new IllegalArgumentException(
                    "A antecedência mínima não pode ser negativa."
            );
        }

        return jdbc.query(
                """
                        WITH transition_time AS MATERIALIZED (
                            SELECT clock_timestamp() AS occurred_at
                        )
                        UPDATE appointments AS a
                           SET status = 'CANCELLED',
                               updated_at = t.occurred_at
                          FROM transition_time AS t
                         WHERE a.tenant_id = ?
                           AND a.id = ?
                           AND a.status = ?
                           AND a.start_at > t.occurred_at
                           AND (
                                a.status <> 'PENDING_CONFIRMATION'
                                OR a.expires_at > t.occurred_at
                           )
                           AND t.occurred_at <= (
                                a.start_at -
                                make_interval(
                                    hours => CAST(? AS INTEGER)
                                )
                           )
                        RETURNING a.updated_at
                        """,
                (rs, rowNum) -> rs.getObject(
                        "updated_at",
                        OffsetDateTime.class
                ).toInstant(),
                tenantId,
                bookingId,
                expectedStatus.name(),
                minimumCancellationNoticeHours
        ).stream().findFirst();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<Instant> completeIfAllowed(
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
                        WITH transition_time AS MATERIALIZED (
                            SELECT clock_timestamp() AS occurred_at
                        )
                        UPDATE appointments AS a
                           SET status = 'COMPLETED',
                               updated_at = t.occurred_at
                          FROM transition_time AS t
                         WHERE a.tenant_id = ?
                           AND a.id = ?
                           AND a.status = 'CONFIRMED'
                           AND a.end_at <= t.occurred_at
                        RETURNING a.updated_at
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
    public Optional<Booking> findByIdForUpdate(
            UUID tenantId,
            UUID bookingId
    ) {

        return jdbc.query(
                """
                        SELECT *
                        FROM appointments
                        WHERE tenant_id = ?
                          AND id = ?
                        FOR UPDATE
                        """,
                this::mapBooking,
                tenantId,
                bookingId
        ).stream().findFirst();
    }

    @Override
    public boolean isOperationallyEligible(
            UUID tenantId,
            UUID professionalId,
            UUID serviceId
    ) {

        String sql = """
                SELECT EXISTS (
                    SELECT 1
                    FROM professional_services ps
                
                    INNER JOIN professionals p
                        ON p.id = ps.professional_id
                       AND p.tenant_id = ps.tenant_id
                
                    INNER JOIN spa_services s
                        ON s.id = ps.service_id
                       AND s.tenant_id = ps.tenant_id
                
                    WHERE ps.tenant_id = ?
                      AND ps.professional_id = ?
                      AND ps.service_id = ?
                      AND p.status = 'ACTIVE'
                      AND s.status = 'ACTIVE'
                )
                """;

        Boolean eligible = jdbc.queryForObject(
                sql,
                Boolean.class,
                tenantId,
                professionalId,
                serviceId
        );

        return Boolean.TRUE.equals(eligible);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<Instant> markNoShowIfAllowed(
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
                        WITH transition_time AS MATERIALIZED (
                            SELECT clock_timestamp() AS occurred_at
                        )
                        UPDATE appointments AS a
                           SET status = 'NO_SHOW',
                               updated_at = t.occurred_at
                          FROM transition_time AS t
                         WHERE a.tenant_id = ?
                           AND a.id = ?
                           AND a.status = 'CONFIRMED'
                           AND a.start_at + INTERVAL '15 minutes'
                               <= t.occurred_at
                        RETURNING a.updated_at
                        """,
                (rs, rowNum) -> rs.getObject(
                        "updated_at",
                        OffsetDateTime.class
                ).toInstant(),
                tenantId,
                bookingId
        ).stream().findFirst();
    }

    private Booking mapBooking(
            ResultSet rs,
            int rowNum
    ) throws SQLException {

        Timestamp expiresAt = rs.getTimestamp("expires_at");

        return new Booking(
                rs.getObject("id", UUID.class),
                rs.getObject("tenant_id", UUID.class),
                rs.getObject("customer_id", UUID.class),
                rs.getObject("professional_id", UUID.class),
                rs.getObject("service_id", UUID.class),
                rs.getTimestamp("start_at").toInstant(),
                rs.getTimestamp("end_at").toInstant(),
                rs.getTimestamp("occupied_start_at").toInstant(),
                rs.getTimestamp("occupied_end_at").toInstant(),
                BookingStatus.valueOf(rs.getString("status")),
                rs.getString("service_name_snapshot"),
                rs.getInt("duration_minutes_snapshot"),
                rs.getInt("buffer_before_minutes_snapshot"),
                rs.getInt("buffer_after_minutes_snapshot"),
                rs.getBigDecimal("price_snapshot"),
                rs.getString("customer_message"),
                expiresAt == null ? null : expiresAt.toInstant(),
                rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("updated_at").toInstant(),
                rs.getLong("schedule_revision")
        );
    }

    private boolean hasSqlState(
            Throwable throwable,
            String expectedState
    ) {
        Throwable current = throwable;

        while (current != null) {
            if (current instanceof SQLException sqlException
                    && expectedState.equals(
                    sqlException.getSQLState()
            )) {
                return true;
            }

            current = current.getCause();
        }

        return false;
    }
}
