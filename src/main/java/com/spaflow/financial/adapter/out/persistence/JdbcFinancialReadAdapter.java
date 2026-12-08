package com.spaflow.financial.adapter.out.persistence;

import com.spaflow.financial.application.port.out.FinancialReadPort;
import com.spaflow.financial.domain.model.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;

@Repository
public class JdbcFinancialReadAdapter
        implements FinancialReadPort {

    private final JdbcTemplate jdbc;

    public JdbcFinancialReadAdapter(
            JdbcTemplate jdbc
    ) {
        this.jdbc = jdbc;
    }

    @Override
    public List<FinancialReceivable> findReceivables(
            UUID tenantId,
            UUID appointmentId,
            ReceivableStatus status,
            int limit,
            long offset
    ) {

        String statusValue = status == null
                ? null
                : status.name();

        return jdbc.query(
                """
                        SELECT *
                        FROM financial_receivables
                        WHERE tenant_id = ?
                          AND (
                              CAST(? AS UUID) IS NULL
                              OR appointment_id = CAST(? AS UUID)
                          )
                          AND (
                              CAST(? AS VARCHAR) IS NULL
                              OR status = CAST(? AS VARCHAR)
                          )
                        ORDER BY created_at DESC, id DESC
                        LIMIT ?
                        OFFSET ?
                        """,
                this::mapReceivable,
                tenantId,
                appointmentId,
                appointmentId,
                statusValue,
                statusValue,
                limit,
                offset
        );
    }

    @Override
    public List<FinancialPayment> findPayments(
            UUID tenantId,
            UUID receivableId,
            int limit,
            long offset
    ) {

        return jdbc.query(
                """
                        SELECT *
                        FROM financial_payments
                        WHERE tenant_id = ?
                          AND receivable_id = ?
                        ORDER BY received_at DESC, id DESC
                        LIMIT ?
                        OFFSET ?
                        """,
                this::mapPayment,
                tenantId,
                receivableId,
                limit,
                offset
        );
    }

    @Override
    public List<FinancialRefund> findRefunds(
            UUID tenantId,
            UUID receivableId,
            int limit,
            long offset
    ) {

        return jdbc.query(
                """
                        SELECT r.*
                        FROM financial_refunds r
                        INNER JOIN financial_payments p
                            ON p.tenant_id = r.tenant_id
                           AND p.id = r.payment_id
                        WHERE r.tenant_id = ?
                          AND p.receivable_id = ?
                        ORDER BY r.refunded_at DESC, r.id DESC
                        LIMIT ?
                        OFFSET ?
                        """,
                this::mapRefund,
                tenantId,
                receivableId,
                limit,
                offset
        );
    }

    @Override
    public List<FinancialDiscountAudit> findDiscounts(
            UUID tenantId,
            UUID receivableId,
            int limit,
            long offset
    ) {

        return jdbc.query(
                """
                        SELECT *
                        FROM financial_discount_audit
                        WHERE tenant_id = ?
                          AND receivable_id = ?
                        ORDER BY created_at DESC, id DESC
                        LIMIT ?
                        OFFSET ?
                        """,
                this::mapDiscount,
                tenantId,
                receivableId,
                limit,
                offset
        );
    }

    private FinancialReceivable mapReceivable(
            ResultSet rs,
            int rowNum
    ) throws SQLException {

        return new FinancialReceivable(
                rs.getObject("id", UUID.class),
                rs.getObject("tenant_id", UUID.class),
                rs.getObject("appointment_id", UUID.class),
                Money.of(rs.getBigDecimal("original_amount")),
                Money.of(rs.getBigDecimal("discount_amount")),
                ReceivableStatus.valueOf(rs.getString("status")),
                rs.getLong("version"),
                rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("updated_at").toInstant()
        );
    }

    private FinancialPayment mapPayment(
            ResultSet rs,
            int rowNum
    ) throws SQLException {

        return new FinancialPayment(
                rs.getObject("id", UUID.class),
                rs.getObject("tenant_id", UUID.class),
                rs.getObject("receivable_id", UUID.class),
                Money.of(rs.getBigDecimal("amount")),
                PaymentMethod.valueOf(rs.getString("method")),
                PaymentSource.valueOf(rs.getString("source")),
                rs.getString("idempotency_key"),
                rs.getString("request_fingerprint"),
                rs.getString("external_reference"),
                rs.getString("provider"),
                rs.getString("notes"),
                rs.getTimestamp("received_at").toInstant(),
                rs.getObject("created_by", UUID.class),
                rs.getTimestamp("created_at").toInstant()
        );
    }

    private FinancialRefund mapRefund(
            ResultSet rs,
            int rowNum
    ) throws SQLException {

        return new FinancialRefund(
                rs.getObject("id", UUID.class),
                rs.getObject("tenant_id", UUID.class),
                rs.getObject("payment_id", UUID.class),
                Money.of(rs.getBigDecimal("amount")),
                rs.getString("reason"),
                PaymentSource.valueOf(rs.getString("source")),
                rs.getString("idempotency_key"),
                rs.getString("request_fingerprint"),
                rs.getString("provider"),
                rs.getString("external_reference"),
                rs.getTimestamp("refunded_at").toInstant(),
                rs.getObject("created_by", UUID.class),
                rs.getTimestamp("created_at").toInstant()
        );
    }

    private FinancialDiscountAudit mapDiscount(
            ResultSet rs,
            int rowNum
    ) throws SQLException {

        return new FinancialDiscountAudit(
                rs.getObject("id", UUID.class),
                rs.getObject("tenant_id", UUID.class),
                rs.getObject("receivable_id", UUID.class),
                Money.of(rs.getBigDecimal("previous_discount")),
                Money.of(rs.getBigDecimal("new_discount")),
                rs.getString("reason"),
                rs.getString("idempotency_key"),
                rs.getString("request_fingerprint"),
                rs.getObject("created_by", UUID.class),
                rs.getTimestamp("created_at").toInstant()
        );
    }
}
