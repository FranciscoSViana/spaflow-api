package com.spaflow.financial.adapter.out.persistence;

import com.spaflow.financial.application.port.out.FinancialDiscountAuditRepositoryPort;
import com.spaflow.financial.domain.model.FinancialDiscountAudit;
import com.spaflow.financial.domain.model.Money;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcFinancialDiscountAuditRepositoryAdapter
        implements FinancialDiscountAuditRepositoryPort {

    private final JdbcTemplate jdbc;

    public JdbcFinancialDiscountAuditRepositoryAdapter(
            JdbcTemplate jdbc
    ) {
        this.jdbc = jdbc;
    }

    @Override
    public void insert(FinancialDiscountAudit audit) {

        jdbc.update("""
                        INSERT INTO financial_discount_audit (
                            id,
                            tenant_id,
                            receivable_id,
                            previous_discount,
                            new_discount,
                            reason,
                            idempotency_key,
                            request_fingerprint,
                            created_by,
                            created_at
                        )
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                audit.id(),
                audit.tenantId(),
                audit.receivableId(),
                audit.previousDiscount().amount(),
                audit.newDiscount().amount(),
                audit.reason(),
                audit.idempotencyKey(),
                audit.requestFingerprint(),
                audit.createdBy(),
                Timestamp.from(audit.createdAt())
        );
    }

    @Override
    public Optional<FinancialDiscountAudit> findByIdempotencyKey(
            UUID tenantId,
            String idempotencyKey
    ) {

        return jdbc.query("""
                                SELECT *
                                FROM financial_discount_audit
                                WHERE tenant_id = ?
                                  AND idempotency_key = ?
                                """,
                        this::map,
                        tenantId,
                        idempotencyKey
                )
                .stream()
                .findFirst();
    }

    @Override
    public List<FinancialDiscountAudit> findByReceivableId(
            UUID tenantId,
            UUID receivableId
    ) {

        return jdbc.query("""
                        SELECT *
                        FROM financial_discount_audit
                        WHERE tenant_id = ?
                          AND receivable_id = ?
                        ORDER BY created_at, id
                        """,
                this::map,
                tenantId,
                receivableId
        );
    }

    private FinancialDiscountAudit map(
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
