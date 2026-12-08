package com.spaflow.financial.adapter.out.persistence;

import com.spaflow.financial.application.port.out.FinancialExpenseRepositoryPort;
import com.spaflow.financial.domain.model.ExpenseStatus;
import com.spaflow.financial.domain.model.FinancialExpense;
import com.spaflow.financial.domain.model.Money;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcFinancialExpenseRepositoryAdapter
        implements FinancialExpenseRepositoryPort {

    private final JdbcTemplate jdbc;

    public JdbcFinancialExpenseRepositoryAdapter(
            JdbcTemplate jdbc
    ) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void insert(FinancialExpense value) {

        jdbc.update("""
                        INSERT INTO financial_expenses (
                            id,
                            tenant_id,
                            category_id,
                            category_name_snapshot,
                            description,
                            supplier_name,
                            document_reference,
                            notes,
                            amount,
                            currency,
                            competence_date,
                            due_date,
                            status,
                            idempotency_key,
                            request_fingerprint,
                            created_by,
                            approved_by,
                            approved_at,
                            cancelled_by,
                            cancelled_at,
                            cancellation_reason,
                            version,
                            created_at,
                            updated_at
                        )
                        VALUES (
                            ?, ?, ?, ?, ?, ?, ?, ?,
                            ?, ?, ?, ?, ?, ?, ?, ?,
                            ?, ?, ?, ?, ?, ?, ?, ?
                        )
                        """,
                value.id(),
                value.tenantId(),
                value.categoryId(),
                value.categoryNameSnapshot(),
                value.description(),
                value.supplierName(),
                value.documentReference(),
                value.notes(),
                value.amount().amount(),
                Money.CURRENCY,
                value.competenceDate(),
                value.dueDate(),
                value.status().name(),
                value.idempotencyKey(),
                value.requestFingerprint(),
                value.createdBy(),
                value.approvedBy(),
                timestamp(value.approvedAt()),
                value.cancelledBy(),
                timestamp(value.cancelledAt()),
                value.cancellationReason(),
                value.version(),
                Timestamp.from(value.createdAt()),
                Timestamp.from(value.updatedAt())
        );
    }

    @Override
    public Optional<FinancialExpense> findById(
            UUID tenantId,
            UUID expenseId
    ) {

        return jdbc.query("""
                        SELECT *
                        FROM financial_expenses
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                this::map,
                tenantId,
                expenseId
        ).stream().findFirst();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<FinancialExpense> findByIdForUpdate(
            UUID tenantId,
            UUID expenseId
    ) {

        return jdbc.query("""
                        SELECT *
                        FROM financial_expenses
                        WHERE tenant_id = ?
                          AND id = ?
                        FOR UPDATE
                        """,
                this::map,
                tenantId,
                expenseId
        ).stream().findFirst();
    }

    @Override
    public Optional<FinancialExpense> findByIdempotencyKey(
            UUID tenantId,
            String idempotencyKey
    ) {

        return jdbc.query("""
                        SELECT *
                        FROM financial_expenses
                        WHERE tenant_id = ?
                          AND idempotency_key = ?
                        """,
                this::map,
                tenantId,
                idempotencyKey
        ).stream().findFirst();
    }

    @Override
    public List<FinancialExpense> findAll(

            UUID tenantId,
            UUID categoryId,
            ExpenseStatus status,
            LocalDate dueFrom,
            LocalDate dueTo,
            int limit,
            long offset

    ) {

        String statusName =
                status == null ? null : status.name();

        return jdbc.query("""
                        SELECT *
                        FROM financial_expenses
                        WHERE tenant_id = ?
                          AND (
                              CAST(? AS UUID) IS NULL
                              OR category_id = CAST(? AS UUID)
                          )
                          AND (
                              CAST(? AS VARCHAR) IS NULL
                              OR status = CAST(? AS VARCHAR)
                          )
                          AND (
                              CAST(? AS DATE) IS NULL
                              OR due_date >= CAST(? AS DATE)
                          )
                          AND (
                              CAST(? AS DATE) IS NULL
                              OR due_date <= CAST(? AS DATE)
                          )
                        ORDER BY due_date ASC, id ASC
                        LIMIT ?
                        OFFSET ?
                        """,
                this::map,
                tenantId,
                categoryId,
                categoryId,
                statusName,
                statusName,
                dueFrom,
                dueFrom,
                dueTo,
                dueTo,
                limit,
                offset
        );
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean update(
            FinancialExpense value,
            long expectedVersion
    ) {

        if (expectedVersion < 0
                || value.version()
                != Math.incrementExact(expectedVersion)) {

            throw new IllegalArgumentException(
                    "Invalid expense version transition"
            );
        }

        return jdbc.update("""
                        UPDATE financial_expenses
                        SET status = ?,
                            approved_by = ?,
                            approved_at = ?,
                            cancelled_by = ?,
                            cancelled_at = ?,
                            cancellation_reason = ?,
                            version = ?,
                            updated_at = ?
                        WHERE tenant_id = ?
                          AND id = ?
                          AND version = ?
                          AND category_id = ?
                          AND amount = ?
                          AND updated_at <= ?
                          AND status <> 'CANCELLED'
                          AND (
                              (
                                  status = 'PENDING_APPROVAL'
                                  AND ? IN ('APPROVED', 'CANCELLED')
                              )
                              OR
                              (
                                  status = 'APPROVED'
                                  AND ? IN (
                                      'PARTIALLY_PAID',
                                      'PAID',
                                      'CANCELLED'
                                  )
                              )
                              OR
                              (
                                  status = 'PARTIALLY_PAID'
                                  AND ? IN (
                                      'APPROVED',
                                      'PARTIALLY_PAID',
                                      'PAID'
                                  )
                              )
                              OR
                              (
                                  status = 'PAID'
                                  AND ? IN (
                                      'APPROVED',
                                      'PARTIALLY_PAID'
                                  )
                              )
                          )
                        """,
                value.status().name(),
                value.approvedBy(),
                timestamp(value.approvedAt()),
                value.cancelledBy(),
                timestamp(value.cancelledAt()),
                value.cancellationReason(),
                value.version(),
                Timestamp.from(value.updatedAt()),
                value.tenantId(),
                value.id(),
                expectedVersion,
                value.categoryId(),
                value.amount().amount(),
                Timestamp.from(value.updatedAt()),
                value.status().name(),
                value.status().name(),
                value.status().name(),
                value.status().name()
        ) == 1;
    }

    private FinancialExpense map(
            ResultSet rs,
            int rowNum
    ) throws SQLException {

        return new FinancialExpense(
                rs.getObject("id", UUID.class),
                rs.getObject("tenant_id", UUID.class),
                rs.getObject("category_id", UUID.class),
                rs.getString("category_name_snapshot"),
                rs.getString("description"),
                rs.getString("supplier_name"),
                rs.getString("document_reference"),
                rs.getString("notes"),
                Money.of(rs.getBigDecimal("amount")),
                rs.getObject(
                        "competence_date",
                        LocalDate.class
                ),
                rs.getObject(
                        "due_date",
                        LocalDate.class
                ),
                ExpenseStatus.valueOf(
                        rs.getString("status")
                ),
                rs.getString("idempotency_key"),
                rs.getString("request_fingerprint"),
                rs.getObject("created_by", UUID.class),
                rs.getObject("approved_by", UUID.class),
                instant(rs, "approved_at"),
                rs.getObject("cancelled_by", UUID.class),
                instant(rs, "cancelled_at"),
                rs.getString("cancellation_reason"),
                rs.getLong("version"),
                instant(rs, "created_at"),
                instant(rs, "updated_at")
        );
    }

    private Timestamp timestamp(Instant value) {

        return value == null
                ? null
                : Timestamp.from(value);
    }

    private Instant instant(
            ResultSet rs,
            String column
    ) throws SQLException {

        Timestamp value = rs.getTimestamp(column);

        return value == null
                ? null
                : value.toInstant();
    }
}
