package com.spaflow.customer.adapter.out.persistence;

import com.spaflow.customer.application.port.out.OtpNotificationEligibilityPort;
import com.spaflow.customer.domain.model.VerificationChannel;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
public class JdbcOtpNotificationEligibilityAdapter implements OtpNotificationEligibilityPort {

    private final JdbcTemplate jdbc;

    public JdbcOtpNotificationEligibilityAdapter(
            JdbcTemplate jdbc
    ) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean isEligible(
            UUID notificationId,
            UUID tenantId,
            UUID verificationId,
            UUID claimToken,
            VerificationChannel channel,
            String codeHash,
            String destination
    ) {

        Boolean eligible = jdbc.queryForObject(
                """
                        SELECT EXISTS (
                            SELECT 1
                            FROM otp_notification_outbox o
                        
                            JOIN public_customer_verifications v
                              ON v.tenant_id = o.tenant_id
                             AND v.id = o.verification_id
                        
                            WHERE o.id = ?
                              AND o.tenant_id = ?
                              AND o.verification_id = ?
                              AND o.claim_token = ?
                              AND o.channel = ?
                              AND o.status = 'PROCESSING'
                              AND o.locked_until > clock_timestamp()
                              AND o.expires_at > clock_timestamp()
                        
                              AND v.purpose IN (
                                  'BOOKING_CREATION',
                                  'BOOKING_MANAGEMENT'
                              )
                        
                              AND v.verification_channel = o.channel
                              AND v.expires_at > clock_timestamp()
                              AND v.consumed_at IS NULL
                              AND v.verification_token_hash IS NULL
                              AND v.attempts < 5
                        
                              AND (
                                  (
                                      o.channel = 'EMAIL'
                                      AND v.email_code_hash = ?
                                      AND v.email = ?
                                      AND v.email_verified_at IS NULL
                                  )
                                  OR
                                  (
                                      o.channel = 'SMS'
                                      AND v.sms_code_hash = ?
                                      AND v.phone = ?
                                      AND v.sms_verified_at IS NULL
                                  )
                              )
                        )
                        """,
                Boolean.class,
                notificationId,
                tenantId,
                verificationId,
                claimToken,
                channel.name(),
                codeHash,
                destination,
                codeHash,
                destination
        );

        return Boolean.TRUE.equals(eligible);
    }
}
