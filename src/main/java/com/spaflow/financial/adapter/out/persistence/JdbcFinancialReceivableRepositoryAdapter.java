package com.spaflow.financial.adapter.out.persistence;

import com.spaflow.financial.application.port.out.FinancialReceivableRepositoryPort;
import com.spaflow.financial.domain.model.FinancialReceivable;
import com.spaflow.financial.domain.model.Money;
import com.spaflow.financial.domain.model.ReceivableStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcFinancialReceivableRepositoryAdapter implements FinancialReceivableRepositoryPort {

    private final JdbcTemplate jdbc;

    public JdbcFinancialReceivableRepositoryAdapter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void insert(FinancialReceivable value) {

        jdbc.update("""
                        INSERT INTO financial_receivables (
                            id,
                            tenant_id,
                            appointment_id,
                            original_amount,
                            discount_amount,
                            currency,
                            status,
                            version,
                            created_at,
                            updated_at
                        )
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                value.id(),
                value.tenantId(),
                value.appointmentId(),
                value.originalAmount().amount(),
                value.discountAmount().amount(),
                Money.CURRENCY,
                value.status().name(),
                value.version(),
                Timestamp.from(value.createdAt()),
                Timestamp.from(value.updatedAt())
        );
    }

    @Override
    public Optional<FinancialReceivable> findById(
            UUID tenantId,
            UUID id
    ) {

        return jdbc.query("""
                                SELECT *
                                FROM financial_receivables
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
    public Optional<FinancialReceivable> findByAppointmentId(
            UUID tenantId,
            UUID appointmentId
    ) {

        return jdbc.query("""
                                SELECT *
                                FROM financial_receivables
                                WHERE tenant_id = ?
                                  AND appointment_id = ?
                                """,
                        this::map,
                        tenantId,
                        appointmentId
                )
                .stream()
                .findFirst();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<FinancialReceivable> findByIdForUpdate(
            UUID tenantId,
            UUID id
    ) {

        return jdbc.query("""
                                SELECT *
                                FROM financial_receivables
                                WHERE tenant_id = ?
                                  AND id = ?
                                FOR UPDATE
                                """,
                        this::map,
                        tenantId,
                        id
                )
                .stream()
                .findFirst();
    }

    @Override
    public boolean update(
            FinancialReceivable value,
            long expectedVersion
    ) {

        if (expectedVersion < 0
                || value.version() != Math.incrementExact(expectedVersion)) {

            throw new IllegalArgumentException(
                    "Invalid receivable version transition"
            );
        }

        return jdbc.update("""
                        UPDATE financial_receivables
                        SET discount_amount = ?,
                            status = ?,
                            version = ?,
                            updated_at = ?
                        WHERE tenant_id = ?
                          AND id = ?
                          AND version = ?
                          AND appointment_id = ?
                          AND original_amount = ?
                          AND updated_at <= ?
                          AND status <> 'CANCELLED'
                        """,
                value.discountAmount().amount(),
                value.status().name(),
                value.version(),
                Timestamp.from(value.updatedAt()),
                value.tenantId(),
                value.id(),
                expectedVersion,
                value.appointmentId(),
                value.originalAmount().amount(),
                Timestamp.from(value.updatedAt())
        ) == 1;
    }

    private FinancialReceivable map(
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
}
