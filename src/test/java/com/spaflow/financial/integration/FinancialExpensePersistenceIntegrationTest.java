package com.spaflow.financial.integration;

import com.spaflow.financial.application.port.out.*;
import com.spaflow.financial.domain.model.*;
import com.spaflow.shared.support.CatalogVisibilityHttpIntegrationTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.IllegalTransactionStateException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class FinancialExpensePersistenceIntegrationTest
        extends CatalogVisibilityHttpIntegrationTestSupport {

    private static final String FINGERPRINT =
            "b".repeat(64);

    @Autowired
    private FinancialExpenseCategoryRepositoryPort categories;

    @Autowired
    private FinancialExpenseRepositoryPort expenses;

    @Autowired
    private FinancialExpensePaymentRepositoryPort payments;

    @Autowired
    private FinancialExpenseReversalRepositoryPort reversals;

    @Autowired
    private FinancialExpenseHistoryRepositoryPort histories;

    @Test
    void shouldApplyExpenseMigrations() {

        Integer count = jdbc.queryForObject("""
                        SELECT COUNT(*)
                        FROM flyway_schema_history
                        WHERE version IN ('046', '047', '048')
                          AND success = TRUE
                        """,
                Integer.class
        );

        assertEquals(3, count);
    }

    @Test
    void shouldPersistAndReadCategory() {

        FinancialExpenseCategory category =
                createCategory(tenantA.tenantId());

        assertEquals(
                category,
                categories.findById(
                        tenantA.tenantId(),
                        category.id()
                ).orElseThrow()
        );
    }

    @Test
    void shouldIsolateCategoryByTenant() {

        FinancialExpenseCategory category =
                createCategory(tenantA.tenantId());

        assertTrue(
                categories.findById(
                        tenantB.tenantId(),
                        category.id()
                ).isEmpty()
        );
    }

    @Test
    void shouldRejectDuplicateCategoryIgnoringCase() {

        FinancialExpenseCategory category =
                createCategory(tenantA.tenantId());

        FinancialExpenseCategory duplicate =
                FinancialExpenseCategory.create(
                        tenantA.tenantId(),
                        category.name().toUpperCase(
                                java.util.Locale.ROOT
                        ),
                        null,
                        now()
                );

        assertThrows(
                DataIntegrityViolationException.class,
                () -> transactions.executeWithoutResult(
                        status -> categories.insert(duplicate)
                )
        );
    }

    @Test
    void shouldAllowSameCategoryNameAcrossTenants() {

        FinancialExpenseCategory categoryA =
                createCategory(tenantA.tenantId());

        FinancialExpenseCategory categoryB =
                FinancialExpenseCategory.create(
                        tenantB.tenantId(),
                        categoryA.name(),
                        null,
                        now()
                );

        transactions.executeWithoutResult(
                status -> categories.insert(categoryB)
        );

        assertTrue(
                categories.findByName(
                        tenantB.tenantId(),
                        categoryA.name()
                ).isPresent()
        );
    }

    @Test
    void shouldPersistExpenseAndCreationHistory() {

        FinancialExpense expense = createExpense();

        FinancialExpense persisted =
                expenses.findById(
                        tenantA.tenantId(),
                        expense.id()
                ).orElseThrow();

        assertEquals(expense, persisted);

        var history = histories.findByExpenseId(
                tenantA.tenantId(),
                expense.id(),
                20,
                0
        );

        assertEquals(1, history.size());

        assertEquals(
                ExpenseEventType.CREATED,
                history.getFirst().eventType()
        );
    }

    @Test
    void shouldIsolateExpenseAndHistoryByTenant() {

        FinancialExpense expense = createExpense();

        assertTrue(
                expenses.findById(
                        tenantB.tenantId(),
                        expense.id()
                ).isEmpty()
        );

        assertTrue(
                histories.findByExpenseId(
                        tenantB.tenantId(),
                        expense.id(),
                        20,
                        0
                ).isEmpty()
        );
    }

    @Test
    void shouldRejectStaleExpenseVersion() {

        FinancialExpense expense = createExpense();

        transactions.executeWithoutResult(status -> {

            FinancialExpense locked =
                    expenses.findByIdForUpdate(
                            tenantA.tenantId(),
                            expense.id()
                    ).orElseThrow();

            FinancialExpense approved =
                    locked.approve(managerA, now());

            assertTrue(
                    expenses.update(
                            approved,
                            locked.version()
                    )
            );

            assertFalse(
                    expenses.update(
                            approved,
                            locked.version()
                    )
            );

            // Testa apenas a proteção de versão,
            // sem deixar uma operação incompleta persistida.
            status.setRollbackOnly();
        });
    }

    @Test
    void shouldRequireTransactionForExpenseLock() {

        FinancialExpense expense = createExpense();

        assertThrows(
                IllegalTransactionStateException.class,
                () -> expenses.findByIdForUpdate(
                        tenantA.tenantId(),
                        expense.id()
                )
        );
    }

    @Test
    void shouldPersistPaymentAndCalculateTotal() {

        FinancialExpense expense = createApprovedExpense();

        FinancialExpensePayment payment =
                registerPayment(expense, "400.00");

        assertEquals(
                payment,
                payments.findById(
                        tenantA.tenantId(),
                        payment.id()
                ).orElseThrow()
        );

        assertAmount(
                "400.00",
                payments.sumByExpenseId(
                        tenantA.tenantId(),
                        expense.id()
                )
        );

        FinancialExpense persisted =
                expenses.findById(
                        tenantA.tenantId(),
                        expense.id()
                ).orElseThrow();

        assertEquals(
                ExpenseStatus.PARTIALLY_PAID,
                persisted.status()
        );
    }

    @Test
    void shouldPersistReversalAndCalculateTotals() {

        FinancialExpense expense = createApprovedExpense();

        FinancialExpensePayment payment =
                registerPayment(expense, "1000.00");

        FinancialExpenseReversal reversal =
                registerReversal(payment, "250.00");

        assertEquals(
                reversal,
                reversals.findById(
                        tenantA.tenantId(),
                        reversal.id()
                ).orElseThrow()
        );

        assertAmount(
                "250.00",
                reversals.sumByPaymentId(
                        tenantA.tenantId(),
                        payment.id()
                )
        );

        assertAmount(
                "250.00",
                reversals.sumByExpenseId(
                        tenantA.tenantId(),
                        expense.id()
                )
        );

        FinancialExpense persisted =
                expenses.findById(
                        tenantA.tenantId(),
                        expense.id()
                ).orElseThrow();

        assertEquals(
                ExpenseStatus.PARTIALLY_PAID,
                persisted.status()
        );
    }

    @Test
    void shouldIsolatePaymentsAndReversalsByTenant() {

        FinancialExpense expense = createApprovedExpense();

        FinancialExpensePayment payment =
                registerPayment(expense, "500.00");

        FinancialExpenseReversal reversal =
                registerReversal(payment, "100.00");

        assertTrue(
                payments.findById(
                        tenantB.tenantId(),
                        payment.id()
                ).isEmpty()
        );

        assertTrue(
                reversals.findById(
                        tenantB.tenantId(),
                        reversal.id()
                ).isEmpty()
        );

        assertAmount(
                "0.00",
                payments.sumByExpenseId(
                        tenantB.tenantId(),
                        expense.id()
                )
        );

        assertAmount(
                "0.00",
                reversals.sumByExpenseId(
                        tenantB.tenantId(),
                        expense.id()
                )
        );
    }

    @Test
    void shouldRejectCrossTenantPaymentReference() {

        FinancialExpense expense = createApprovedExpense();

        FinancialExpensePayment invalid =
                FinancialExpensePayment.create(
                        tenantB.tenantId(),
                        expense.id(),
                        money("100"),
                        PaymentMethod.PIX,
                        key(),
                        FINGERPRINT,
                        null,
                        now(),
                        managerB,
                        now()
                );

        assertThrows(
                DataIntegrityViolationException.class,
                () -> transactions.executeWithoutResult(
                        status -> payments.insert(invalid)
                )
        );
    }

    @Test
    void shouldRejectCrossTenantReversalReference() {

        FinancialExpense expense = createApprovedExpense();

        FinancialExpensePayment payment =
                registerPayment(expense, "500.00");

        Instant time = now();

        FinancialExpenseReversal invalid =
                new FinancialExpenseReversal(
                        UUID.randomUUID(),
                        tenantB.tenantId(),
                        payment.id(),
                        money("100"),
                        "Reversão inválida",
                        key(),
                        FINGERPRINT,
                        time,
                        managerB,
                        time
                );

        assertThrows(
                DataIntegrityViolationException.class,
                () -> transactions.executeWithoutResult(
                        status -> reversals.insert(invalid)
                )
        );
    }

    @Test
    void shouldRollbackPaymentWhenTransactionFails() {

        FinancialExpense expense = createApprovedExpense();

        assertThrows(
                IllegalStateException.class,
                () -> transactions.executeWithoutResult(
                        status -> {

                            registerPayment(expense, "300.00");

                            throw new IllegalStateException(
                                    "Simulated failure"
                            );
                        }
                )
        );

        assertAmount(
                "0.00",
                payments.sumByExpenseId(
                        tenantA.tenantId(),
                        expense.id()
                )
        );

        FinancialExpense persisted =
                expenses.findById(
                        tenantA.tenantId(),
                        expense.id()
                ).orElseThrow();

        assertEquals(
                ExpenseStatus.APPROVED,
                persisted.status()
        );

        assertEquals(1L, persisted.version());

        assertEquals(
                2,
                histories.findByExpenseId(
                        tenantA.tenantId(),
                        expense.id(),
                        20,
                        0
                ).size()
        );
    }

    private FinancialExpenseCategory createCategory(
            UUID tenantId
    ) {

        FinancialExpenseCategory category =
                FinancialExpenseCategory.create(
                        tenantId,
                        "Energia-" + key(),
                        null,
                        now()
                );

        transactions.executeWithoutResult(
                status -> categories.insert(category)
        );

        return category;
    }

    private FinancialExpense createExpense() {

        FinancialExpenseCategory category =
                createCategory(tenantA.tenantId());

        Instant time = now();

        FinancialExpense expense =
                FinancialExpense.create(
                        tenantA.tenantId(),
                        category,
                        "Conta de energia",
                        "Fornecedor",
                        "FAT-001",
                        null,
                        money("1000"),
                        LocalDate.of(2026, 12, 1),
                        LocalDate.of(2026, 12, 15),
                        key(),
                        FINGERPRINT,
                        managerA,
                        time
                );

        transactions.executeWithoutResult(status -> {

            expenses.insert(expense);

            histories.insert(
                    FinancialExpenseHistory.create(
                            null,
                            expense,
                            ExpenseEventType.CREATED,
                            null,
                            null,
                            null,
                            expense.idempotencyKey(),
                            expense.requestFingerprint(),
                            managerA,
                            time
                    )
            );
        });

        return expense;
    }

    private FinancialExpense createApprovedExpense() {

        FinancialExpense expense = createExpense();

        return transactions.execute(status -> {

            FinancialExpense locked =
                    expenses.findByIdForUpdate(
                            tenantA.tenantId(),
                            expense.id()
                    ).orElseThrow();

            Instant time = now();

            FinancialExpense approved =
                    locked.approve(managerA, time);

            assertTrue(
                    expenses.update(
                            approved,
                            locked.version()
                    )
            );

            histories.insert(
                    FinancialExpenseHistory.create(
                            locked,
                            approved,
                            ExpenseEventType.APPROVED,
                            null,
                            null,
                            null,
                            key(),
                            FINGERPRINT,
                            managerA,
                            time
                    )
            );

            return approved;
        });
    }

    private FinancialExpensePayment registerPayment(
            FinancialExpense expense,
            String amount
    ) {

        return transactions.execute(status -> {

            FinancialExpense locked =
                    expenses.findByIdForUpdate(
                            tenantA.tenantId(),
                            expense.id()
                    ).orElseThrow();

            FinancialTotal totalPaid =
                    FinancialTotal.of(
                            payments.sumByExpenseId(
                                    locked.tenantId(),
                                    locked.id()
                            )
                    );

            FinancialTotal totalReversed =
                    FinancialTotal.of(
                            reversals.sumByExpenseId(
                                    locked.tenantId(),
                                    locked.id()
                            )
                    );

            Instant time = now();

            FinancialExpense updated =
                    locked.registerPayment(
                            money(amount),
                            totalPaid,
                            totalReversed,
                            time
                    );

            FinancialExpensePayment payment =
                    FinancialExpensePayment.create(
                            locked.tenantId(),
                            locked.id(),
                            money(amount),
                            PaymentMethod.PIX,
                            key(),
                            FINGERPRINT,
                            null,
                            time,
                            managerA,
                            time
                    );

            payments.insert(payment);

            assertTrue(
                    expenses.update(
                            updated,
                            locked.version()
                    )
            );

            histories.insert(
                    FinancialExpenseHistory.create(
                            locked,
                            updated,
                            ExpenseEventType.PAYMENT_REGISTERED,
                            payment.id(),
                            null,
                            null,
                            payment.idempotencyKey(),
                            payment.requestFingerprint(),
                            managerA,
                            time
                    )
            );

            return payment;
        });
    }

    private FinancialExpenseReversal registerReversal(
            FinancialExpensePayment payment,
            String amount
    ) {

        return transactions.execute(status -> {

            FinancialExpense locked =
                    expenses.findByIdForUpdate(
                            tenantA.tenantId(),
                            payment.expenseId()
                    ).orElseThrow();

            FinancialTotal totalPaid =
                    FinancialTotal.of(
                            payments.sumByExpenseId(
                                    locked.tenantId(),
                                    locked.id()
                            )
                    );

            FinancialTotal totalReversed =
                    FinancialTotal.of(
                            reversals.sumByExpenseId(
                                    locked.tenantId(),
                                    locked.id()
                            )
                    );

            FinancialTotal paymentReversed =
                    FinancialTotal.of(
                            reversals.sumByPaymentId(
                                    locked.tenantId(),
                                    payment.id()
                            )
                    );

            Instant time = now();

            FinancialExpenseReversal reversal =
                    FinancialExpenseReversal.create(
                            payment,
                            money(amount),
                            paymentReversed,
                            "Devolução do fornecedor",
                            key(),
                            FINGERPRINT,
                            time,
                            managerA,
                            time
                    );

            FinancialExpense updated =
                    locked.registerReversal(
                            reversal.amount(),
                            totalPaid,
                            totalReversed,
                            time
                    );

            reversals.insert(reversal);

            assertTrue(
                    expenses.update(
                            updated,
                            locked.version()
                    )
            );

            histories.insert(
                    FinancialExpenseHistory.create(
                            locked,
                            updated,
                            ExpenseEventType.PAYMENT_REVERSED,
                            payment.id(),
                            reversal.id(),
                            reversal.reason(),
                            reversal.idempotencyKey(),
                            reversal.requestFingerprint(),
                            managerA,
                            time
                    )
            );

            return reversal;
        });
    }

    private Instant now() {

        return Instant.now().truncatedTo(
                ChronoUnit.MICROS
        );
    }

    private String key() {

        return UUID.randomUUID().toString();
    }

    private Money money(String value) {

        return Money.of(new BigDecimal(value));
    }

    private void assertAmount(
            String expected,
            BigDecimal actual
    ) {

        assertEquals(
                0,
                new BigDecimal(expected).compareTo(actual)
        );
    }
}
