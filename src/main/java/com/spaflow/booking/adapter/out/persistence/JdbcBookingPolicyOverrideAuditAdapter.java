package com.spaflow.booking.adapter.out.persistence;

import com.spaflow.booking.application.port.out.BookingPolicyOverrideAuditPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.UUID;

@Repository
public class JdbcBookingPolicyOverrideAuditAdapter
        implements BookingPolicyOverrideAuditPort {

    private final JdbcTemplate jdbcTemplate;

    public JdbcBookingPolicyOverrideAuditAdapter(
            JdbcTemplate jdbcTemplate
    ) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(
            UUID tenantId,
            UUID bookingId,
            UUID actorUserId,
            String operation,
            String reason
    ) {
        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(bookingId);
        Objects.requireNonNull(actorUserId);
        Objects.requireNonNull(operation);
        Objects.requireNonNull(reason);

        jdbcTemplate.update(
                """
                        INSERT INTO booking_policy_override_audit (
                            id,
                            tenant_id,
                            booking_id,
                            actor_user_id,
                            operation,
                            reason,
                            created_at
                        )
                        VALUES (?, ?, ?, ?, ?, ?, NOW())
                        """,
                UUID.randomUUID(),
                tenantId,
                bookingId,
                actorUserId,
                operation,
                reason
        );
    }
}
