package com.spaflow.booking.adapter.out.persistence;

import com.spaflow.booking.application.port.out
        .PublicBookingVerifiedContactRepositoryPort;
import com.spaflow.customer.domain.model.VerificationChannel;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcPublicBookingVerifiedContactRepositoryAdapter implements PublicBookingVerifiedContactRepositoryPort {

    private final JdbcTemplate jdbc;

    public JdbcPublicBookingVerifiedContactRepositoryAdapter(
            JdbcTemplate jdbc
    ) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<VerifiedContact> find(
            UUID tenantId,
            UUID bookingId
    ) {

        String sql = """
                SELECT
                    p.tenant_id,
                    p.booking_id,
                    v.id AS verification_id,
                    v.full_name,
                    v.email,
                    v.phone,
                    v.verification_channel
                FROM public_booking_idempotency p
                
                INNER JOIN public_customer_verifications v
                    ON v.tenant_id = p.tenant_id
                    AND v.id = p.verification_id
                
                WHERE p.tenant_id = ?
                  AND p.booking_id = ?
                  AND v.purpose = 'BOOKING_CREATION'
                  AND v.consumed_at IS NOT NULL
                  AND v.verification_token_hash IS NOT NULL
                
                  AND (
                      (
                          v.verification_channel = 'EMAIL'
                          AND v.email_verified_at IS NOT NULL
                      )
                      OR
                      (
                          v.verification_channel = 'SMS'
                          AND v.sms_verified_at IS NOT NULL
                      )
                  )
                """;

        return jdbc.query(
                sql,
                (rs, rowNum) -> new VerifiedContact(
                        rs.getObject(
                                "tenant_id",
                                UUID.class
                        ),
                        rs.getObject(
                                "booking_id",
                                UUID.class
                        ),
                        rs.getObject(
                                "verification_id",
                                UUID.class
                        ),
                        rs.getString("full_name"),
                        rs.getString("email"),
                        rs.getString("phone"),
                        VerificationChannel.valueOf(
                                rs.getString(
                                        "verification_channel"
                                )
                        )
                ),
                tenantId,
                bookingId
        ).stream().findFirst();
    }
}
