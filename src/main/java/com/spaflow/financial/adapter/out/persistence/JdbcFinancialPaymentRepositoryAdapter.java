package com.spaflow.financial.adapter.out.persistence;

import com.spaflow.financial.application.port.out.FinancialPaymentRepositoryPort;
import com.spaflow.financial.domain.model.FinancialPayment;
import com.spaflow.financial.domain.model.Money;
import com.spaflow.financial.domain.model.PaymentMethod;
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
public class JdbcFinancialPaymentRepositoryAdapter implements FinancialPaymentRepositoryPort {

    private final JdbcTemplate jdbc;

    public JdbcFinancialPaymentRepositoryAdapter(
            JdbcTemplate jdbc
    ) {
        this.jdbc = jdbc;
    }

    @Override
    public void insert(FinancialPayment value) {

        jdbc.update("""
                        INSERT INTO financial_payments (
                            id,
                            tenant_id,
                            receivable_id,
                            amount,
                            method,
                            source,
                            idempotency_key,
                            request_fingerprint,
                            external_reference,
                            provider,
                            notes,
                            received_at,
                            created_by,
                            created_at
                        )
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                value.id(),
                value.tenantId(),
                value.receivableId(),
                value.amount().amount(),
                value.method().name(),
                value.source().name(),
                value.idempotencyKey(),
                value.requestFingerprint(),
                value.externalReference(),
                value.provider(),
                value.notes(),
                Timestamp.from(value.receivedAt()),
                value.createdBy(),
                Timestamp.from(value.createdAt())
        );
    }

    @Override
    public Optional<FinancialPayment> findById(
            UUID tenantId,
            UUID id
    ) {

        return jdbc.query("""
                                SELECT *
                                FROM financial_payments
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
    public Optional<FinancialPayment> findByIdempotencyKey(
            UUID tenantId,
            String key
    ) {

        return jdbc.query("""
                                SELECT *
                                FROM financial_payments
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
    public List<FinancialPayment> findByReceivableId(
            UUID tenantId,
            UUID id
    ) {

        return jdbc.query("""
                        SELECT *
                        FROM financial_payments
                        WHERE tenant_id = ?
                          AND receivable_id = ?
                        ORDER BY received_at, id
                        """,
                this::map,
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
                        SELECT COALESCE(SUM(amount), 0.00)
                        FROM financial_payments
                        WHERE tenant_id = ?
                          AND receivable_id = ?
                        """,
                BigDecimal.class,
                tenantId,
                id
        );
    }

    private FinancialPayment map(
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
}
