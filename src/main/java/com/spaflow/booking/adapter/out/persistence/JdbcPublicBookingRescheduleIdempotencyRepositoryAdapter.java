package com.spaflow.booking.adapter.out.persistence;

import com.spaflow.booking.application.port.out.PublicBookingRescheduleIdempotencyRepositoryPort;
import com.spaflow.booking.domain.model.BookingStatus;
import com.spaflow.booking.domain.model.PublicBookingRescheduleIdempotency;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class JdbcPublicBookingRescheduleIdempotencyRepositoryAdapter implements PublicBookingRescheduleIdempotencyRepositoryPort {

    private final JdbcTemplate jdbc;

    public JdbcPublicBookingRescheduleIdempotencyRepositoryAdapter(
            JdbcTemplate jdbc
    ) {

        this.jdbc = jdbc;
    }

    @Override
    public Optional<PublicBookingRescheduleIdempotency> find(
            UUID tenantId,
            UUID bookingId,
            UUID idempotencyKey
    ) {

        String sql = """
                SELECT
                    tenant_id,
                    booking_id,
                    idempotency_key,
                    request_hash,
                    result_start_at,
                    result_end_at,
                    result_status,
                    result_can_cancel,
                    result_can_reschedule,
                    created_at
                FROM public_booking_reschedule_idempotency
                WHERE tenant_id = ?
                  AND booking_id = ?
                  AND idempotency_key = ?
                """;

        return jdbc.query(
                sql,
                this::map,
                tenantId,
                bookingId,
                idempotencyKey
        ).stream().findFirst();
    }

    @Override
    public void save(
            PublicBookingRescheduleIdempotency idempotency
    ) {

        String sql = """
                INSERT INTO public_booking_reschedule_idempotency (
                    tenant_id,
                    booking_id,
                    idempotency_key,
                    request_hash,
                    result_start_at,
                    result_end_at,
                    result_status,
                    result_can_cancel,
                    result_can_reschedule,
                    created_at
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """;

        jdbc.update(
                sql,
                idempotency.tenantId(),
                idempotency.bookingId(),
                idempotency.idempotencyKey(),
                idempotency.requestHash(),
                OffsetDateTime.ofInstant(
                        idempotency.resultStart(),
                        ZoneOffset.UTC
                ),
                OffsetDateTime.ofInstant(
                        idempotency.resultEnd(),
                        ZoneOffset.UTC
                ),
                idempotency.resultStatus().name(),
                idempotency.resultCanCancel(),
                idempotency.resultCanReschedule(),
                OffsetDateTime.ofInstant(
                        idempotency.createdAt(),
                        ZoneOffset.UTC
                )
        );
    }

    private PublicBookingRescheduleIdempotency map(
            ResultSet rs,
            int rowNum
    ) throws SQLException {

        return new PublicBookingRescheduleIdempotency(

                rs.getObject(
                        "tenant_id",
                        UUID.class
                ),

                rs.getObject(
                        "booking_id",
                        UUID.class
                ),

                rs.getObject(
                        "idempotency_key",
                        UUID.class
                ),

                rs.getString("request_hash"),

                rs.getObject(
                        "result_start_at",
                        OffsetDateTime.class
                ).toInstant(),

                rs.getObject(
                        "result_end_at",
                        OffsetDateTime.class
                ).toInstant(),

                BookingStatus.valueOf(
                        rs.getString("result_status")
                ),

                rs.getBoolean("result_can_cancel"),

                rs.getBoolean("result_can_reschedule"),

                rs.getObject(
                        "created_at",
                        OffsetDateTime.class
                ).toInstant()
        );
    }
}
