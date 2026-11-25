package com.spaflow.booking.adapter.out.persistence;

import com.spaflow.booking.application.port.out.BookingIdempotencyPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcBookingIdempotencyAdapter
        implements BookingIdempotencyPort {

    private final JdbcTemplate jdbc;

    public JdbcBookingIdempotencyAdapter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean claim(UUID tenantId, String key, String hash) {
        int rows = jdbc.update("""
                INSERT INTO booking_idempotency
                    (tenant_id, idempotency_key, request_hash)
                VALUES (?, ?, ?)
                ON CONFLICT (tenant_id, idempotency_key)
                DO NOTHING
                """, tenantId, key, hash);

        return rows == 1;
    }

    @Override
    public Optional<Entry> find(UUID tenantId, String key) {
        return jdbc.query("""
                        SELECT request_hash, booking_id
                        FROM booking_idempotency
                        WHERE tenant_id = ?
                          AND idempotency_key = ?
                        """,
                (rs, rowNum) -> new Entry(
                        rs.getString("request_hash"),
                        rs.getObject("booking_id", UUID.class)
                ),
                tenantId,
                key
        ).stream().findFirst();
    }

    @Override
    public void complete(UUID tenantId, String key, UUID bookingId) {
        int rows = jdbc.update("""
                UPDATE booking_idempotency
                SET booking_id = ?
                WHERE tenant_id = ?
                  AND idempotency_key = ?
                  AND booking_id IS NULL
                """, bookingId, tenantId, key);

        if (rows != 1) {
            throw new IllegalStateException(
                    "Não foi possível concluir a operação idempotente."
            );
        }
    }
}
