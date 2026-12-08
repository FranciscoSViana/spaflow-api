package com.spaflow.notification.adapter.out.persistence;

import com.spaflow.notification.application.port.out.FinancialNotificationContextPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcFinancialNotificationContextAdapter
        implements FinancialNotificationContextPort {

    private static final String FIND_PAYMENT_SQL = """
            SELECT
                fp.id AS payment_id,
                fp.tenant_id,
                fp.amount,
                fp.method,
                fp.received_at,
                fp.created_at,
                COALESCE(
                    NULLIF(TRIM(ts.public_name), ''),
                    t.name
                ) AS tenant_name,
                t.timezone,
                c.full_name AS customer_name,
                c.email AS customer_email,
                c.phone AS customer_phone,
                a.service_name_snapshot AS service_name
            FROM financial_payments fp
            INNER JOIN financial_receivables fr
                ON fr.tenant_id = fp.tenant_id
                AND fr.id = fp.receivable_id
            INNER JOIN appointments a
                ON a.tenant_id = fr.tenant_id
                AND a.id = fr.appointment_id
            INNER JOIN customers c
                ON c.tenant_id = a.tenant_id
                AND c.id = a.customer_id
            INNER JOIN tenants t
                ON t.id = fp.tenant_id
            LEFT JOIN tenant_settings ts
                ON ts.tenant_id = t.id
            WHERE fp.tenant_id = ?
                AND fp.id = ?
            """;

    private static final String FIND_REFUND_SQL = """
            SELECT
                rf.id AS refund_id,
                rf.tenant_id,
                rf.amount,
                rf.refunded_at,
                rf.created_at,
                COALESCE(
                    NULLIF(TRIM(ts.public_name), ''),
                    t.name
                ) AS tenant_name,
                t.timezone,
                c.full_name AS customer_name,
                c.email AS customer_email,
                c.phone AS customer_phone,
                a.service_name_snapshot AS service_name
            FROM financial_refunds rf
            INNER JOIN financial_payments fp
                ON fp.tenant_id = rf.tenant_id
                AND fp.id = rf.payment_id
            INNER JOIN financial_receivables fr
                ON fr.tenant_id = fp.tenant_id
                AND fr.id = fp.receivable_id
            INNER JOIN appointments a
                ON a.tenant_id = fr.tenant_id
                AND a.id = fr.appointment_id
            INNER JOIN customers c
                ON c.tenant_id = a.tenant_id
                AND c.id = a.customer_id
            INNER JOIN tenants t
                ON t.id = rf.tenant_id
            LEFT JOIN tenant_settings ts
                ON ts.tenant_id = t.id
            WHERE rf.tenant_id = ?
                AND rf.id = ?
            """;

    private final JdbcTemplate jdbc;

    public JdbcFinancialNotificationContextAdapter(
            JdbcTemplate jdbc
    ) {

        this.jdbc = Objects.requireNonNull(jdbc);
    }

    @Override
    public Optional<PaymentContext> findPayment(
            UUID tenantId,
            UUID paymentId
    ) {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(paymentId);

        return jdbc.query(
                FIND_PAYMENT_SQL,
                this::mapPayment,
                tenantId,
                paymentId
        ).stream().findFirst();
    }

    @Override
    public Optional<RefundContext> findRefund(
            UUID tenantId,
            UUID refundId
    ) {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(refundId);

        return jdbc.query(
                FIND_REFUND_SQL,
                this::mapRefund,
                tenantId,
                refundId
        ).stream().findFirst();
    }

    private PaymentContext mapPayment(
            ResultSet rs,
            int rowNum
    ) throws SQLException {

        return new PaymentContext(
                rs.getObject("payment_id", UUID.class),
                mapCustomer(rs),
                rs.getBigDecimal("amount"),
                rs.getString("method"),
                readInstant(rs, "received_at"),
                readInstant(rs, "created_at")
        );
    }

    private RefundContext mapRefund(
            ResultSet rs,
            int rowNum
    ) throws SQLException {

        return new RefundContext(
                rs.getObject("refund_id", UUID.class),
                mapCustomer(rs),
                rs.getBigDecimal("amount"),
                readInstant(rs, "refunded_at"),
                readInstant(rs, "created_at")
        );
    }

    private CustomerContext mapCustomer(
            ResultSet rs
    ) throws SQLException {

        return new CustomerContext(
                rs.getObject("tenant_id", UUID.class),
                rs.getString("tenant_name"),
                rs.getString("customer_name"),
                rs.getString("customer_email"),
                rs.getString("customer_phone"),
                rs.getString("service_name"),
                ZoneId.of(rs.getString("timezone"))
        );
    }

    private Instant readInstant(
            ResultSet rs,
            String column
    ) throws SQLException {

        return rs.getObject(
                column,
                OffsetDateTime.class
        ).toInstant();
    }
}
