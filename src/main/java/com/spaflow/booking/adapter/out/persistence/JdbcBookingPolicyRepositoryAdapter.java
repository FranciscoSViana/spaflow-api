package com.spaflow.booking.adapter.out.persistence;

import com.spaflow.booking.application.port.out.BookingPolicyRepositoryPort;
import com.spaflow.booking.domain.model.BookingPolicy;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcBookingPolicyRepositoryAdapter implements BookingPolicyRepositoryPort {

    private final JdbcTemplate jdbc;

    public JdbcBookingPolicyRepositoryAdapter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<BookingPolicy> findByTenantId(UUID tenantId) {
        var results = jdbc.query("""
                SELECT
                  COALESCE((booking_policy_json ->> 'minimumBookingNoticeMinutes')::integer, 120),
                  COALESCE((booking_policy_json ->> 'maximumBookingAdvanceDays')::integer, 60),
                  COALESCE((booking_policy_json ->> 'minimumCancellationNoticeHours')::integer, 12),
                  COALESCE((booking_policy_json ->> 'minimumRescheduleNoticeHours')::integer, 24),
                  COALESCE((booking_policy_json ->> 'maximumFutureBookingsPerCustomer')::integer, 3),
                  COALESCE((booking_policy_json ->> 'maximumReschedulesPerBooking')::integer, 2)
                FROM tenant_settings WHERE tenant_id = ?
                """, (rs, rowNum) -> new BookingPolicy(
                rs.getInt(1), rs.getInt(2), rs.getInt(3),
                rs.getInt(4), rs.getInt(5), rs.getInt(6)
        ), tenantId);
        return results.stream().findFirst();
    }

    @Override
    public boolean update(UUID tenantId, BookingPolicy policy) {
        int updated = jdbc.update("""
                        UPDATE tenant_settings
                        SET booking_policy_json = jsonb_build_object(
                            'minimumBookingNoticeMinutes', ?,
                            'maximumBookingAdvanceDays', ?,
                            'minimumCancellationNoticeHours', ?,
                            'minimumRescheduleNoticeHours', ?,
                            'maximumFutureBookingsPerCustomer', ?,
                            'maximumReschedulesPerBooking', ?
                        ), updated_at = now()
                        WHERE tenant_id = ?
                        """,
                policy.minimumBookingNoticeMinutes(),
                policy.maximumBookingAdvanceDays(),
                policy.minimumCancellationNoticeHours(),
                policy.minimumRescheduleNoticeHours(),
                policy.maximumFutureBookingsPerCustomer(),
                policy.maximumReschedulesPerBooking(),
                tenantId);
        return updated == 1;
    }
}
