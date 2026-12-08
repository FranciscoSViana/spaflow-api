package com.spaflow.financial.integration;

import com.spaflow.financial.application.port.in.FinancialExpenseUseCase;
import com.spaflow.financial.application.port.in.FinancialExpenseUseCase.*;
import com.spaflow.financial.application.port.in.FinancialUseCase.OperationResult;
import com.spaflow.financial.application.port.out.FinancialExpensePaymentRepositoryPort;
import com.spaflow.financial.application.port.out.FinancialExpenseReversalRepositoryPort;
import com.spaflow.financial.domain.exception.FinancialDomainException;
import com.spaflow.financial.domain.model.*;
import com.spaflow.shared.support.CatalogVisibilityHttpIntegrationTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FinancialExpenseConcurrencyIntegrationTest
        extends CatalogVisibilityHttpIntegrationTestSupport {

    @Autowired
    private FinancialExpenseUseCase financialExpenses;

    @Autowired
    private FinancialExpensePaymentRepositoryPort payments;

    @Autowired
    private FinancialExpenseReversalRepositoryPort reversals;

    private enum Outcome {

        SUCCESS,
        DOMAIN_REJECTED
    }

    @Test
    void shouldPreventConcurrentOverpayment()
            throws Exception {

        FinancialExpense expense =
                approvedExpense();

        List<Outcome> results = race(
                () -> execute(() ->
                        financialExpenses.registerPayment(
                                paymentCommand(
                                        expense,
                                        "700",
                                        key()
                                )
                        )
                ),
                () -> execute(() ->
                        financialExpenses.registerPayment(
                                paymentCommand(
                                        expense,
                                        "700",
                                        key()
                                )
                        )
                )
        );

        assertOneSuccessAndOneRejection(results);

        assertAmount(
                "700.00",
                payments.sumByExpenseId(
                        tenantA.tenantId(),
                        expense.id()
                )
        );

        assertEquals(
                ExpenseStatus.PARTIALLY_PAID,
                financialExpenses.getExpense(
                        tenantA.tenantId(),
                        expense.id()
                ).expense().status()
        );
    }

    @Test
    void shouldDeduplicateConcurrentPaymentRequests()
            throws Exception {

        FinancialExpense expense =
                approvedExpense();

        ExpensePaymentCommand command =
                paymentCommand(
                        expense,
                        "500",
                        key()
                );

        List<OperationResult<FinancialExpensePayment>>
                results = race(
                () -> financialExpenses.registerPayment(
                        command
                ),
                () -> financialExpenses.registerPayment(
                        command
                )
        );

        assertEquals(
                results.get(0).value().id(),
                results.get(1).value().id()
        );

        assertEquals(
                1L,
                results.stream()
                        .filter(result -> !result.replayed())
                        .count()
        );

        assertAmount(
                "500.00",
                payments.sumByExpenseId(
                        tenantA.tenantId(),
                        expense.id()
                )
        );
    }

    @Test
    void shouldPreventConcurrentExcessiveReversal()
            throws Exception {

        FinancialExpense expense =
                approvedExpense();

        FinancialExpensePayment payment =
                financialExpenses.registerPayment(
                        paymentCommand(
                                expense,
                                "1000",
                                key()
                        )
                ).value();

        List<Outcome> results = race(
                () -> execute(() ->
                        financialExpenses.registerReversal(
                                reversalCommand(
                                        payment,
                                        "700",
                                        key()
                                )
                        )
                ),
                () -> execute(() ->
                        financialExpenses.registerReversal(
                                reversalCommand(
                                        payment,
                                        "700",
                                        key()
                                )
                        )
                )
        );

        assertOneSuccessAndOneRejection(results);

        assertAmount(
                "700.00",
                reversals.sumByPaymentId(
                        tenantA.tenantId(),
                        payment.id()
                )
        );

        assertAmount(
                "300.00",
                financialExpenses.getExpense(
                        tenantA.tenantId(),
                        expense.id()
                ).balance().netPaid().amount()
        );
    }

    @Test
    void shouldDeduplicateConcurrentReversalRequests()
            throws Exception {

        FinancialExpense expense =
                approvedExpense();

        FinancialExpensePayment payment =
                financialExpenses.registerPayment(
                        paymentCommand(
                                expense,
                                "1000",
                                key()
                        )
                ).value();

        ExpenseReversalCommand command =
                reversalCommand(
                        payment,
                        "400",
                        key()
                );

        List<OperationResult<FinancialExpenseReversal>>
                results = race(
                () -> financialExpenses.registerReversal(
                        command
                ),
                () -> financialExpenses.registerReversal(
                        command
                )
        );

        assertEquals(
                results.get(0).value().id(),
                results.get(1).value().id()
        );

        assertEquals(
                1L,
                results.stream()
                        .filter(result -> !result.replayed())
                        .count()
        );

        assertAmount(
                "400.00",
                reversals.sumByPaymentId(
                        tenantA.tenantId(),
                        payment.id()
                )
        );
    }

    @Test
    void shouldSerializePaymentAndCancellation()
            throws Exception {

        FinancialExpense expense =
                approvedExpense();

        List<Outcome> results = race(
                () -> execute(() ->
                        financialExpenses.registerPayment(
                                paymentCommand(
                                        expense,
                                        "1000",
                                        key()
                                )
                        )
                ),
                () -> execute(() ->
                        financialExpenses.cancelExpense(
                                new CancelExpenseCommand(
                                        tenantA.tenantId(),
                                        expense.id(),
                                        managerA,
                                        "Cancelamento",
                                        key()
                                )
                        )
                )
        );

        assertOneSuccessAndOneRejection(results);

        ExpenseDetails details =
                financialExpenses.getExpense(
                        tenantA.tenantId(),
                        expense.id()
                );

        if (details.expense().status()
                == ExpenseStatus.CANCELLED) {

            assertAmount(
                    "0.00",
                    details.balance().netPaid().amount()
            );

        } else {

            assertEquals(
                    ExpenseStatus.PAID,
                    details.expense().status()
            );

            assertAmount(
                    "1000.00",
                    details.balance().netPaid().amount()
            );
        }
    }

    @Test
    void shouldDeduplicateConcurrentApproval()
            throws Exception {

        FinancialExpense expense =
                pendingExpense();

        ApproveExpenseCommand command =
                new ApproveExpenseCommand(
                        tenantA.tenantId(),
                        expense.id(),
                        managerA,
                        key()
                );

        List<OperationResult<FinancialExpenseHistory>>
                results = race(
                () -> financialExpenses.approveExpense(
                        command
                ),
                () -> financialExpenses.approveExpense(
                        command
                )
        );

        assertEquals(
                results.get(0).value().id(),
                results.get(1).value().id()
        );

        assertEquals(
                1L,
                results.stream()
                        .filter(result -> !result.replayed())
                        .count()
        );

        assertEquals(
                1L,
                financialExpenses.getExpense(
                        tenantA.tenantId(),
                        expense.id()
                ).expense().version()
        );
    }

    // =========================================================
    // EXECUÇÃO CONCORRENTE
    // =========================================================

    private <T> List<T> race(
            Callable<T> first,
            Callable<T> second
    ) throws Exception {

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        CountDownLatch ready =
                new CountDownLatch(2);

        CountDownLatch start =
                new CountDownLatch(1);

        try {

            Future<T> firstFuture =
                    executor.submit(() -> {

                        ready.countDown();

                        if (!start.await(
                                10,
                                TimeUnit.SECONDS
                        )) {

                            throw new IllegalStateException(
                                    "Timeout aguardando início."
                            );
                        }

                        return first.call();
                    });

            Future<T> secondFuture =
                    executor.submit(() -> {

                        ready.countDown();

                        if (!start.await(
                                10,
                                TimeUnit.SECONDS
                        )) {

                            throw new IllegalStateException(
                                    "Timeout aguardando início."
                            );
                        }

                        return second.call();
                    });

            assertTrue(
                    ready.await(
                            10,
                            TimeUnit.SECONDS
                    )
            );

            start.countDown();

            return List.of(
                    firstFuture.get(
                            30,
                            TimeUnit.SECONDS
                    ),
                    secondFuture.get(
                            30,
                            TimeUnit.SECONDS
                    )
            );

        } finally {

            start.countDown();

            executor.shutdownNow();

            assertTrue(
                    executor.awaitTermination(
                            10,
                            TimeUnit.SECONDS
                    )
            );
        }
    }

    private Outcome execute(Runnable operation) {

        try {

            operation.run();

            return Outcome.SUCCESS;

        } catch (FinancialDomainException exception) {

            return Outcome.DOMAIN_REJECTED;
        }
    }

    private void assertOneSuccessAndOneRejection(
            List<Outcome> results
    ) {

        assertEquals(
                1L,
                results.stream()
                        .filter(result ->
                                result == Outcome.SUCCESS
                        )
                        .count()
        );

        assertEquals(
                1L,
                results.stream()
                        .filter(result ->
                                result == Outcome.DOMAIN_REJECTED
                        )
                        .count()
        );
    }

    // =========================================================
    // HELPERS
    // =========================================================

    private FinancialExpense pendingExpense() {

        FinancialExpenseCategory category =
                financialExpenses.createCategory(
                        tenantA.tenantId(),
                        "Categoria-" + key(),
                        null
                );

        return financialExpenses.createExpense(
                new CreateExpenseCommand(
                        tenantA.tenantId(),
                        category.id(),
                        managerA,
                        "Despesa concorrente",
                        "Fornecedor",
                        null,
                        null,
                        money("1000"),
                        LocalDate.of(2026, 12, 1),
                        LocalDate.of(2026, 12, 15),
                        key()
                )
        ).value();
    }

    private FinancialExpense approvedExpense() {

        FinancialExpense expense =
                pendingExpense();

        financialExpenses.approveExpense(
                new ApproveExpenseCommand(
                        tenantA.tenantId(),
                        expense.id(),
                        managerA,
                        key()
                )
        );

        return financialExpenses.getExpense(
                tenantA.tenantId(),
                expense.id()
        ).expense();
    }

    private ExpensePaymentCommand paymentCommand(
            FinancialExpense expense,
            String amount,
            String key
    ) {

        return new ExpensePaymentCommand(
                tenantA.tenantId(),
                expense.id(),
                managerA,
                money(amount),
                PaymentMethod.PIX,
                null,
                null,
                key
        );
    }

    private ExpenseReversalCommand reversalCommand(
            FinancialExpensePayment payment,
            String amount,
            String key
    ) {

        return new ExpenseReversalCommand(
                tenantA.tenantId(),
                payment.id(),
                managerA,
                money(amount),
                "Reversão concorrente",
                null,
                key
        );
    }

    private Money money(String value) {

        return Money.of(
                new BigDecimal(value)
        );
    }

    private String key() {

        return UUID.randomUUID().toString();
    }

    private void assertAmount(
            String expected,
            BigDecimal actual
    ) {

        assertEquals(
                0,
                new BigDecimal(expected)
                        .compareTo(actual)
        );
    }
}
