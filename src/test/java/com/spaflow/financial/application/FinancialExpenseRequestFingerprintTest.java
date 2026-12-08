package com.spaflow.financial.application;

import com.spaflow.financial.application.port.in.FinancialExpenseUseCase.*;
import com.spaflow.financial.application.usecase.FinancialExpenseRequestFingerprint;
import com.spaflow.financial.domain.model.Money;
import com.spaflow.financial.domain.model.PaymentMethod;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class FinancialExpenseRequestFingerprintTest {

    private final UUID tenantId = UUID.randomUUID();
    private final UUID expenseId = UUID.randomUUID();
    private final UUID categoryId = UUID.randomUUID();
    private final UUID paymentId = UUID.randomUUID();
    private final UUID actorId = UUID.randomUUID();

    @Test
    void shouldGenerateStableExpenseFingerprint() {

        CreateExpenseCommand command = expense(
                "Conta de energia",
                "1000.00"
        );

        String first =
                FinancialExpenseRequestFingerprint
                        .createExpense(command);

        String second =
                FinancialExpenseRequestFingerprint
                        .createExpense(command);

        assertEquals(first, second);
        assertEquals(64, first.length());
        assertTrue(first.matches("[0-9a-f]{64}"));
    }

    @Test
    void shouldNormalizeExpenseDescription() {

        assertEquals(
                FinancialExpenseRequestFingerprint.createExpense(
                        expense("Conta de energia", "1000")
                ),
                FinancialExpenseRequestFingerprint.createExpense(
                        expense(" Conta de energia ", "1000.00")
                )
        );
    }

    @Test
    void shouldDetectChangedExpenseAmount() {

        assertNotEquals(
                FinancialExpenseRequestFingerprint.createExpense(
                        expense("Energia", "1000")
                ),
                FinancialExpenseRequestFingerprint.createExpense(
                        expense("Energia", "1200")
                )
        );
    }

    @Test
    void shouldDetectChangedExpenseDescription() {

        assertNotEquals(
                FinancialExpenseRequestFingerprint.createExpense(
                        expense("Energia", "1000")
                ),
                FinancialExpenseRequestFingerprint.createExpense(
                        expense("Aluguel", "1000")
                )
        );
    }

    @Test
    void shouldDetectChangedPaymentAmount() {

        assertNotEquals(
                FinancialExpenseRequestFingerprint.registerPayment(
                        payment("100", PaymentMethod.PIX, null)
                ),
                FinancialExpenseRequestFingerprint.registerPayment(
                        payment("200", PaymentMethod.PIX, null)
                )
        );
    }

    @Test
    void shouldDetectChangedPaymentMethod() {

        assertNotEquals(
                FinancialExpenseRequestFingerprint.registerPayment(
                        payment("100", PaymentMethod.PIX, null)
                ),
                FinancialExpenseRequestFingerprint.registerPayment(
                        payment("100", PaymentMethod.CASH, null)
                )
        );
    }

    @Test
    void shouldPreserveOmittedPaymentDate() {

        ExpensePaymentCommand command =
                payment("100", PaymentMethod.PIX, null);

        assertEquals(
                FinancialExpenseRequestFingerprint.registerPayment(
                        command
                ),
                FinancialExpenseRequestFingerprint.registerPayment(
                        command
                )
        );
    }

    @Test
    void shouldDetectChangedPaymentDate() {

        assertNotEquals(
                FinancialExpenseRequestFingerprint.registerPayment(
                        payment(
                                "100",
                                PaymentMethod.PIX,
                                Instant.parse("2026-12-01T12:00:00Z")
                        )
                ),
                FinancialExpenseRequestFingerprint.registerPayment(
                        payment(
                                "100",
                                PaymentMethod.PIX,
                                Instant.parse("2026-12-02T12:00:00Z")
                        )
                )
        );
    }

    @Test
    void shouldDetectChangedApprovalActor() {

        ApproveExpenseCommand first =
                new ApproveExpenseCommand(
                        tenantId,
                        expenseId,
                        actorId,
                        "approval-key"
                );

        ApproveExpenseCommand second =
                new ApproveExpenseCommand(
                        tenantId,
                        expenseId,
                        UUID.randomUUID(),
                        "approval-key"
                );

        assertNotEquals(
                FinancialExpenseRequestFingerprint.approveExpense(first),
                FinancialExpenseRequestFingerprint.approveExpense(second)
        );
    }

    @Test
    void shouldDetectChangedCancellationReason() {

        CancelExpenseCommand first =
                new CancelExpenseCommand(
                        tenantId,
                        expenseId,
                        actorId,
                        "Despesa duplicada",
                        "cancel-key"
                );

        CancelExpenseCommand second =
                new CancelExpenseCommand(
                        tenantId,
                        expenseId,
                        actorId,
                        "Fornecedor incorreto",
                        "cancel-key"
                );

        assertNotEquals(
                FinancialExpenseRequestFingerprint.cancelExpense(first),
                FinancialExpenseRequestFingerprint.cancelExpense(second)
        );
    }

    @Test
    void shouldDetectChangedReversalAmount() {

        ExpenseReversalCommand first =
                new ExpenseReversalCommand(
                        tenantId,
                        paymentId,
                        actorId,
                        money("100"),
                        "Pagamento incorreto",
                        null,
                        "reversal-key"
                );

        ExpenseReversalCommand second =
                new ExpenseReversalCommand(
                        tenantId,
                        paymentId,
                        actorId,
                        money("200"),
                        "Pagamento incorreto",
                        null,
                        "reversal-key"
                );

        assertNotEquals(
                FinancialExpenseRequestFingerprint.registerReversal(first),
                FinancialExpenseRequestFingerprint.registerReversal(second)
        );
    }

    @Test
    void shouldIsolateFingerprintsByTenant() {

        ApproveExpenseCommand first =
                new ApproveExpenseCommand(
                        tenantId,
                        expenseId,
                        actorId,
                        "approval-key"
                );

        ApproveExpenseCommand second =
                new ApproveExpenseCommand(
                        UUID.randomUUID(),
                        expenseId,
                        actorId,
                        "approval-key"
                );

        assertNotEquals(
                FinancialExpenseRequestFingerprint.approveExpense(first),
                FinancialExpenseRequestFingerprint.approveExpense(second)
        );
    }

    private CreateExpenseCommand expense(
            String description,
            String amount
    ) {

        return new CreateExpenseCommand(
                tenantId,
                categoryId,
                actorId,
                description,
                "Fornecedor",
                "DOC-001",
                null,
                money(amount),
                LocalDate.of(2026, 12, 1),
                LocalDate.of(2026, 12, 15),
                "expense-key"
        );
    }

    private ExpensePaymentCommand payment(
            String amount,
            PaymentMethod method,
            Instant paidAt
    ) {

        return new ExpensePaymentCommand(
                tenantId,
                expenseId,
                actorId,
                money(amount),
                method,
                null,
                paidAt,
                "payment-key"
        );
    }

    private Money money(String value) {

        return Money.of(new BigDecimal(value));
    }
}
