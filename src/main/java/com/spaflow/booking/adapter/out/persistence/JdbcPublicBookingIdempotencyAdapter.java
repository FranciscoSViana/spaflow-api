package com.spaflow.booking.adapter.out.persistence;

import com.spaflow.booking.application.port.out
        .PublicBookingIdempotencyPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class JdbcPublicBookingIdempotencyAdapter
        implements PublicBookingIdempotencyPort {

    private final JdbcTemplate jdbc;

    public JdbcPublicBookingIdempotencyAdapter(
            JdbcTemplate jdbc
    ) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Entry> find(
            UUID tenantId,
            UUID idempotencyKey
    ) {

        return jdbc.query(
                """
                        SELECT
                            verification_id,
                            request_hash,
                            booking_id
                        FROM public_booking_idempotency
                        WHERE tenant_id = ?
                          AND idempotency_key = ?
                        """,
                (rs, rowNum) -> new Entry(
                        rs.getObject(
                                "verification_id",
                                UUID.class
                        ),
                        rs.getString("request_hash"),
                        rs.getObject(
                                "booking_id",
                                UUID.class
                        )
                ),
                tenantId,
                idempotencyKey
        ).stream().findFirst();
    }

    @Override
    public void save(
            UUID tenantId,
            UUID idempotencyKey,
            UUID verificationId,
            String requestHash,
            UUID bookingId
    ) {

        int inserted = jdbc.update(
                """
                        INSERT INTO public_booking_idempotency (
                            tenant_id,
                            idempotency_key,
                            verification_id,
                            request_hash,
                            booking_id
                        )
                        VALUES (?, ?, ?, ?, ?)
                        """,
                tenantId,
                idempotencyKey,
                verificationId,
                requestHash,
                bookingId
        );

        if (inserted != 1) {
            throw new IllegalStateException(
                    "Não foi possível registrar a idempotência."
            );
        }
    }
}
