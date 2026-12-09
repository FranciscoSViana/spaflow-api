package com.spaflow.financial.application;

import com.spaflow.financial.application.port.in.FinancialExpenseUseCase.ExpensePaymentCommand;
import com.spaflow.financial.application.port.in.FinancialExpenseUseCase.ExpenseReversalCommand;
import com.spaflow.financial.application.usecase.FinancialExpenseOperationValidator;
import com.spaflow.financial.application.usecase.FinancialExpenseRequestFingerprint;
import com.spaflow.financial.application.usecase.FinancialRequestFingerprint;
import com.spaflow.financial.domain.model.Money;
import com.spaflow.financial.domain.model.PaymentMethod;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class FinancialExpenseFingerprintCompatibilityTest {

    private static final UUID TENANT_ID =
            UUID.fromString(
                    "10000000-0000-0000-0000-000000000001"
            );

    private static final UUID EXPENSE_ID =
            UUID.fromString(
                    "20000000-0000-0000-0000-000000000001"
            );

    private static final UUID PAYMENT_ID =
            UUID.fromString(
                    "30000000-0000-0000-0000-000000000001"
            );

    private static final UUID ACTOR_ID =
            UUID.fromString(
                    "40000000-0000-0000-0000-000000000001"
            );

    private static final Instant ORIGINAL_TIME =
            Instant.parse(
                    "2026-12-09T12:00:00.123456789Z"
            );

    private static final Instant NORMALIZED_TIME =
            Instant.parse(
                    "2026-12-09T12:00:00.123456Z"
            );

    private static final Money AMOUNT =
            Money.of(new BigDecimal("150.00"));

    @Test
    void shouldPreserveHistoricalPaymentFingerprint() {

        String expected =
                FinancialRequestFingerprint.calculate(
                        "EXPENSE_PAYMENT",
                        TENANT_ID.toString(),
                        EXPENSE_ID.toString(),
                        ACTOR_ID.toString(),
                        "150.00",
                        "PIX",
                        "Pagamento de despesa",
                        ORIGINAL_TIME.toString()
                );

        assertEquals(
                expected,
                paymentFingerprint(ORIGINAL_TIME)
        );
    }

    @Test
    void shouldPreserveHistoricalReversalFingerprint() {

        String expected =
                FinancialRequestFingerprint.calculate(
                        "EXPENSE_REVERSAL",
                        TENANT_ID.toString(),
                        PAYMENT_ID.toString(),
                        ACTOR_ID.toString(),
                        "150.00",
                        "Pagamento incorreto",
                        ORIGINAL_TIME.toString()
                );

        assertEquals(
                expected,
                reversalFingerprint(ORIGINAL_TIME)
        );
    }

    @Test
    void shouldPreserveHistoricalPaymentWithOmittedDate() {

        String expected =
                FinancialRequestFingerprint.calculate(
                        "EXPENSE_PAYMENT",
                        TENANT_ID.toString(),
                        EXPENSE_ID.toString(),
                        ACTOR_ID.toString(),
                        "150.00",
                        "PIX",
                        "Pagamento de despesa",
                        null
                );

        assertEquals(
                expected,
                paymentFingerprint(null)
        );
    }

    @Test
    void shouldPreserveHistoricalReversalWithOmittedDate() {

        String expected =
                FinancialRequestFingerprint.calculate(
                        "EXPENSE_REVERSAL",
                        TENANT_ID.toString(),
                        PAYMENT_ID.toString(),
                        ACTOR_ID.toString(),
                        "150.00",
                        "Pagamento incorreto",
                        null
                );

        assertEquals(
                expected,
                reversalFingerprint(null)
        );
    }

    @Test
    void shouldGenerateStablePaymentFingerprint() {

        assertEquals(
                paymentFingerprint(ORIGINAL_TIME),
                paymentFingerprint(ORIGINAL_TIME)
        );
    }

    @Test
    void shouldGenerateStableReversalFingerprint() {

        assertEquals(
                reversalFingerprint(ORIGINAL_TIME),
                reversalFingerprint(ORIGINAL_TIME)
        );
    }

    @Test
    void shouldDistinguishOriginalAndNormalizedPaymentDates() {

        assertNotEquals(
                paymentFingerprint(ORIGINAL_TIME),
                paymentFingerprint(NORMALIZED_TIME)
        );
    }

    @Test
    void shouldDistinguishOriginalAndNormalizedReversalDates() {

        assertNotEquals(
                reversalFingerprint(ORIGINAL_TIME),
                reversalFingerprint(NORMALIZED_TIME)
        );
    }

    @Test
    void shouldDistinguishPaymentDatesWithinSameMicrosecond() {

        Instant different =
                ORIGINAL_TIME.plusNanos(1);

        assertEquals(
                FinancialExpenseOperationValidator
                        .normalizeInstant(ORIGINAL_TIME),
                FinancialExpenseOperationValidator
                        .normalizeInstant(different)
        );

        assertNotEquals(
                paymentFingerprint(ORIGINAL_TIME),
                paymentFingerprint(different)
        );
    }

    @Test
    void shouldDistinguishReversalDatesWithinSameMicrosecond() {

        Instant different =
                ORIGINAL_TIME.plusNanos(1);

        assertEquals(
                FinancialExpenseOperationValidator
                        .normalizeInstant(ORIGINAL_TIME),
                FinancialExpenseOperationValidator
                        .normalizeInstant(different)
        );

        assertNotEquals(
                reversalFingerprint(ORIGINAL_TIME),
                reversalFingerprint(different)
        );
    }

    @Test
    void shouldDistinguishOmittedAndExplicitPaymentDates() {

        assertNotEquals(
                paymentFingerprint(null),
                paymentFingerprint(NORMALIZED_TIME)
        );
    }

    @Test
    void shouldDistinguishOmittedAndExplicitReversalDates() {

        assertNotEquals(
                reversalFingerprint(null),
                reversalFingerprint(NORMALIZED_TIME)
        );
    }

    @Test
    void shouldDistinguishPaymentAndReversalOperations() {

        assertNotEquals(
                paymentFingerprint(ORIGINAL_TIME),
                reversalFingerprint(ORIGINAL_TIME)
        );
    }

    @Test
    void shouldIsolatePaymentFingerprintByTenant() {

        ExpensePaymentCommand otherTenant =
                new ExpensePaymentCommand(
                        UUID.randomUUID(),
                        EXPENSE_ID,
                        ACTOR_ID,
                        AMOUNT,
                        PaymentMethod.PIX,
                        "Pagamento de despesa",
                        ORIGINAL_TIME,
                        "payment-key"
                );

        assertNotEquals(
                paymentFingerprint(ORIGINAL_TIME),
                FinancialExpenseRequestFingerprint
                        .registerPayment(otherTenant)
        );
    }

    @Test
    void shouldIsolateReversalFingerprintByTenant() {

        ExpenseReversalCommand otherTenant =
                new ExpenseReversalCommand(
                        UUID.randomUUID(),
                        PAYMENT_ID,
                        ACTOR_ID,
                        AMOUNT,
                        "Pagamento incorreto",
                        ORIGINAL_TIME,
                        "reversal-key"
                );

        assertNotEquals(
                reversalFingerprint(ORIGINAL_TIME),
                FinancialExpenseRequestFingerprint
                        .registerReversal(otherTenant)
        );
    }

    private String paymentFingerprint(Instant paidAt) {

        ExpensePaymentCommand command =
                new ExpensePaymentCommand(
                        TENANT_ID,
                        EXPENSE_ID,
                        ACTOR_ID,
                        AMOUNT,
                        PaymentMethod.PIX,
                        "Pagamento de despesa",
                        paidAt,
                        "payment-key"
                );

        return FinancialExpenseRequestFingerprint
                .registerPayment(command);
    }

    private String reversalFingerprint(Instant reversedAt) {

        ExpenseReversalCommand command =
                new ExpenseReversalCommand(
                        TENANT_ID,
                        PAYMENT_ID,
                        ACTOR_ID,
                        AMOUNT,
                        "Pagamento incorreto",
                        reversedAt,
                        "reversal-key"
                );

        return FinancialExpenseRequestFingerprint
                .registerReversal(command);
    }
}
