package com.spaflow.customer.adapter.out.persistence;

import com.spaflow.customer.application.dto.CustomerPortalView;
import com.spaflow.customer.application.port.out.CustomerPortalQueryPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcCustomerPortalQueryAdapter
        implements CustomerPortalQueryPort {

    private static final String ACTIVE_CUSTOMER = """
               AND u.status = 'ACTIVE'
               AND u.email_verified_at IS NOT NULL
               AND ca.status = 'ACTIVE'
            """;

    private static final String BOOKING_SELECT = """
            SELECT a.id,
                   a.tenant_id,
                   t.name AS spa_name,
                   t.slug AS spa_slug,
                   a.service_name_snapshot AS service_name,
                   a.start_at,
                   a.end_at,
                   a.status,
                   a.duration_minutes_snapshot,
                   a.price_snapshot
              FROM customer_account_links l
              JOIN appointments a
                ON a.tenant_id = l.tenant_id
               AND a.customer_id = l.customer_id
              JOIN tenants t
                ON t.id = a.tenant_id
              JOIN users u
                ON u.id = l.user_id
              JOIN customer_accounts ca
                ON ca.user_id = u.id
             WHERE l.user_id = ?
            """ + ACTIVE_CUSTOMER;

    private static final String PAYMENT_SELECT = """
            SELECT p.id,
                   p.tenant_id,
                   a.id AS booking_id,
                   t.name AS spa_name,
                   t.slug AS spa_slug,
                   a.service_name_snapshot AS service_name,
                   p.original_amount,
                   p.refunded_amount,
                   p.net_amount,
                   p.currency,
                   p.method,
                   p.source,
                   p.payment_status,
                   p.refund_count,
                   p.received_at,
                   p.last_refunded_at
              FROM customer_account_links l
              JOIN appointments a
                ON a.tenant_id = l.tenant_id
               AND a.customer_id = l.customer_id
              JOIN customer_portal_payment_summary p
                ON p.tenant_id = a.tenant_id
               AND p.appointment_id = a.id
              JOIN tenants t
                ON t.id = a.tenant_id
              JOIN users u
                ON u.id = l.user_id
              JOIN customer_accounts ca
                ON ca.user_id = u.id
             WHERE l.user_id = ?
            """ + ACTIVE_CUSTOMER;

    private static final RowMapper<CustomerPortalView.Profile>
            PROFILE_MAPPER = (rs, rowNum) ->
            new CustomerPortalView.Profile(
                    rs.getObject("id", UUID.class),
                    rs.getString("full_name"),
                    rs.getString("email"),
                    instant(rs, "email_verified_at"),
                    instant(rs, "created_at")
            );

    private static final RowMapper<CustomerPortalView.Spa>
            SPA_MAPPER = (rs, rowNum) ->
            new CustomerPortalView.Spa(
                    rs.getObject("tenant_id", UUID.class),
                    rs.getString("name"),
                    rs.getString("slug"),
                    rs.getString("status"),
                    instant(rs, "linked_at")
            );

    private static final RowMapper<CustomerPortalView.Booking>
            BOOKING_MAPPER = (rs, rowNum) ->
            new CustomerPortalView.Booking(
                    rs.getObject("id", UUID.class),
                    rs.getObject("tenant_id", UUID.class),
                    rs.getString("spa_name"),
                    rs.getString("spa_slug"),
                    rs.getString("service_name"),
                    instant(rs, "start_at"),
                    instant(rs, "end_at"),
                    rs.getString("status"),
                    rs.getInt("duration_minutes_snapshot"),
                    rs.getBigDecimal("price_snapshot")
            );

    private static final RowMapper<CustomerPortalView.Payment>
            PAYMENT_MAPPER = (rs, rowNum) ->
            new CustomerPortalView.Payment(
                    rs.getObject("id", UUID.class),
                    rs.getObject("tenant_id", UUID.class),
                    rs.getObject("booking_id", UUID.class),
                    rs.getString("spa_name"),
                    rs.getString("spa_slug"),
                    rs.getString("service_name"),
                    rs.getBigDecimal("original_amount"),
                    rs.getBigDecimal("refunded_amount"),
                    rs.getBigDecimal("net_amount"),
                    rs.getString("currency").trim(),
                    rs.getString("method"),
                    rs.getString("source"),
                    rs.getString("payment_status"),
                    rs.getLong("refund_count"),
                    instant(rs, "received_at"),
                    instant(rs, "last_refunded_at")
            );

    private final JdbcTemplate jdbcTemplate;

    public JdbcCustomerPortalQueryAdapter(
            JdbcTemplate jdbcTemplate
    ) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public Optional<CustomerPortalView.Profile> findProfile(
            UUID userId
    ) {

        return jdbcTemplate.query(
                """
                        SELECT u.id,
                               u.full_name,
                               u.email,
                               u.email_verified_at,
                               u.created_at
                          FROM users u
                          JOIN customer_accounts ca
                            ON ca.user_id = u.id
                         WHERE u.id = ?
                        """ + ACTIVE_CUSTOMER,
                PROFILE_MAPPER,
                userId
        ).stream().findFirst();
    }

    @Override
    public List<CustomerPortalView.Spa> findSpas(
            UUID userId,
            int limit,
            long offset
    ) {

        return jdbcTemplate.query(
                """
                        SELECT l.tenant_id,
                               t.name,
                               t.slug,
                               t.status,
                               l.linked_at
                          FROM customer_account_links l
                          JOIN tenants t
                            ON t.id = l.tenant_id
                          JOIN users u
                            ON u.id = l.user_id
                          JOIN customer_accounts ca
                            ON ca.user_id = u.id
                         WHERE l.user_id = ?
                        """ + ACTIVE_CUSTOMER + """
                         ORDER BY l.linked_at DESC,
                                  l.tenant_id DESC
                         LIMIT ? OFFSET ?
                        """,
                SPA_MAPPER,
                userId,
                limit,
                offset
        );
    }

    @Override
    public List<CustomerPortalView.Booking> findBookings(
            UUID userId,
            UUID tenantId,
            int limit,
            long offset
    ) {

        String order = """
                 ORDER BY a.start_at DESC,
                          a.id DESC
                 LIMIT ? OFFSET ?
                """;

        if (tenantId == null) {

            return jdbcTemplate.query(
                    BOOKING_SELECT + order,
                    BOOKING_MAPPER,
                    userId,
                    limit,
                    offset
            );
        }

        return jdbcTemplate.query(
                BOOKING_SELECT
                        + " AND a.tenant_id = ? "
                        + order,
                BOOKING_MAPPER,
                userId,
                tenantId,
                limit,
                offset
        );
    }

    @Override
    public Optional<CustomerPortalView.Booking> findBooking(
            UUID userId,
            UUID bookingId
    ) {

        return jdbcTemplate.query(
                BOOKING_SELECT + " AND a.id = ? ",
                BOOKING_MAPPER,
                userId,
                bookingId
        ).stream().findFirst();
    }

    @Override
    public List<CustomerPortalView.Payment> findPayments(
            UUID userId,
            UUID tenantId,
            int limit,
            long offset
    ) {

        String order = """
                 ORDER BY p.received_at DESC,
                          p.id DESC
                 LIMIT ? OFFSET ?
                """;

        if (tenantId == null) {

            return jdbcTemplate.query(
                    PAYMENT_SELECT + order,
                    PAYMENT_MAPPER,
                    userId,
                    limit,
                    offset
            );
        }

        return jdbcTemplate.query(
                PAYMENT_SELECT
                        + " AND p.tenant_id = ? "
                        + order,
                PAYMENT_MAPPER,
                userId,
                tenantId,
                limit,
                offset
        );
    }

    @Override
    public Optional<CustomerPortalView.Payment> findPayment(
            UUID userId,
            UUID paymentId
    ) {

        return jdbcTemplate.query(
                PAYMENT_SELECT + " AND p.id = ? ",
                PAYMENT_MAPPER,
                userId,
                paymentId
        ).stream().findFirst();
    }

    private static Instant instant(
            ResultSet rs,
            String column
    ) throws SQLException {

        Timestamp timestamp = rs.getTimestamp(column);

        return timestamp == null
                ? null
                : timestamp.toInstant();
    }
}
