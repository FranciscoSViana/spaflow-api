package com.spaflow.financial.adapter.out.persistence;

import com.spaflow.financial.application.port.out.FinancialRefundRepositoryPort;
import com.spaflow.financial.domain.model.FinancialRefund;
import com.spaflow.financial.domain.model.Money;
import com.spaflow.financial.domain.model.PaymentSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcFinancialRefundRepositoryAdapter implements FinancialRefundRepositoryPort {

    private final JdbcTemplate jdbc;

    public JdbcFinancialRefundRepositoryAdapter(
            JdbcTemplate jdbc
    ) {
        this.jdbc = jdbc;
    }

    @Override
    public void insert(FinancialRefund value) {

        jdbc.update("""
                        INSERT INTO financial_refunds (
                            id,
                            tenant_id,
                            payment_id,
                            amount,
                            reason,
                            source,
                            idempotency_key,
                            request_fingerprint,
                            provider,
                            external_reference,
                            refunded_at,
                            created_by,
                            created_at
                        )
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                value.id(),
                value.tenantId(),
                value.paymentId(),
                value.amount().amount(),
                value.reason(),
                value.source().name(),
                value.idempotencyKey(),
                value.requestFingerprint(),
                value.provider(),
                value.externalReference(),
                Timestamp.from(value.refundedAt()),
                value.createdBy(),
                Timestamp.from(value.createdAt())
        );
    }

    @Override
    public Optional<FinancialRefund> findById(
            UUID tenantId,
            UUID id
    ) {

        return jdbc.query("""
                                SELECT *
                                FROM financial_refunds
                                WHERE tenant_id = ?
                                  AND id = ?
                                """,
                        this::map,
                        tenantId,
                        id
                )
                .stream()
                .findFirst();
    }

    @Override
    public Optional<FinancialRefund> findByIdempotencyKey(
            UUID tenantId,
            String key
    ) {

        return jdbc.query("""
                                SELECT *
                                FROM financial_refunds
                                WHERE tenant_id = ?
                                  AND idempotency_key = ?
                                """,
                        this::map,
                        tenantId,
                        key
                )
                .stream()
                .findFirst();
    }

    @Override
    public List<FinancialRefund> findByPaymentId(
            UUID tenantId,
            UUID id
    ) {

        return jdbc.query("""
                        SELECT *
                        FROM financial_refunds
                        WHERE tenant_id = ?
                          AND payment_id = ?
                        ORDER BY refunded_at, id
                        """,
                this::map,
                tenantId,
                id
        );
    }

    @Override
    public BigDecimal sumByPaymentId(
            UUID tenantId,
            UUID id
    ) {

        return jdbc.queryForObject("""
                        SELECT COALESCE(SUM(amount), 0.00)
                        FROM financial_refunds
                        WHERE tenant_id = ?
                          AND payment_id = ?
                        """,
                BigDecimal.class,
                tenantId,
                id
        );
    }

    @Override
    public BigDecimal sumByReceivableId(
            UUID tenantId,
            UUID id
    ) {

        return jdbc.queryForObject("""
                        SELECT COALESCE(SUM(r.amount), 0.00)
                        FROM financial_refunds r
                        INNER JOIN financial_payments p
                            ON p.tenant_id = r.tenant_id
                           AND p.id = r.payment_id
                        WHERE r.tenant_id = ?
                          AND p.receivable_id = ?
                        """,
                BigDecimal.class,
                tenantId,
                id
        );
    }

    private FinancialRefund map(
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
}
