package com.spaflow.financial.application;

import com.spaflow.financial.application.usecase.FinancialExpenseOperationValidator;
import com.spaflow.financial.domain.exception.FinancialDomainException;
import com.spaflow.financial.domain.model.Money;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class FinancialExpenseOperationValidatorTest {

    private static final Instant NOW =
            Instant.parse("2026-12-07T15:00:00Z");

    @Test
    void shouldAcceptValidTenant() {

        assertDoesNotThrow(() ->
                FinancialExpenseOperationValidator.requireTenant(
                        UUID.randomUUID()
                )
        );
    }

    @Test
    void shouldRejectNullTenant() {

        assertThrows(
                FinancialDomainException.class,
                () -> FinancialExpenseOperationValidator
                        .requireTenant(null)
        );
    }

    @Test
    void shouldRejectNullActor() {

        assertThrows(
                FinancialDomainException.class,
                () -> FinancialExpenseOperationValidator
                        .requireActor(null)
        );
    }

    @Test
    void shouldRejectNullAmount() {

        assertThrows(
                FinancialDomainException.class,
                () -> FinancialExpenseOperationValidator
                        .requirePositiveAmount(null)
        );
    }

    @Test
    void shouldRejectZeroAmount() {

        assertThrows(
                FinancialDomainException.class,
                () -> FinancialExpenseOperationValidator
                        .requirePositiveAmount(Money.ZERO)
        );
    }

    @Test
    void shouldAcceptPositiveAmount() {

        assertDoesNotThrow(() ->
                FinancialExpenseOperationValidator.requirePositiveAmount(
                        Money.of(new BigDecimal("0.01"))
                )
        );
    }

    @Test
    void shouldAcceptValidIdempotencyKey() {

        assertDoesNotThrow(() ->
                FinancialExpenseOperationValidator
                        .requireIdempotencyKey("expense-123")
        );
    }

    @Test
    void shouldRejectInvalidIdempotencyKeys() {

        String[] keys = {
                null,
                "",
                " ",
                " key",
                "key ",
                "a".repeat(129)
        };

        for (String key : keys) {

            assertThrows(
                    FinancialDomainException.class,
                    () -> FinancialExpenseOperationValidator
                            .requireIdempotencyKey(key)
            );
        }
    }

    @Test
    void shouldNormalizeRequiredText() {

        assertEquals(
                "Conta de energia",
                FinancialExpenseOperationValidator.requiredText(
                        " Conta de energia ",
                        "Description",
                        500
                )
        );
    }

    @Test
    void shouldRejectBlankRequiredText() {

        assertThrows(
                FinancialDomainException.class,
                () -> FinancialExpenseOperationValidator.requiredText(
                        " ",
                        "Description",
                        500
                )
        );
    }

    @Test
    void shouldNormalizeBlankOptionalTextToNull() {

        assertNull(
                FinancialExpenseOperationValidator.optionalText(
                        " ",
                        "Notes",
                        1000
                )
        );
    }

    @Test
    void shouldRejectTextAboveMaximumLength() {

        assertThrows(
                FinancialDomainException.class,
                () -> FinancialExpenseOperationValidator.optionalText(
                        "a".repeat(501),
                        "Reason",
                        500
                )
        );
    }

    @Test
    void shouldUseCurrentTimeWhenDateIsOmitted() {

        assertEquals(
                NOW,
                FinancialExpenseOperationValidator.resolveOccurredAt(
                        null,
                        NOW
                )
        );
    }

    @Test
    void shouldAcceptPastOperationDate() {

        Instant past = NOW.minusSeconds(3600);

        assertEquals(
                past,
                FinancialExpenseOperationValidator.resolveOccurredAt(
                        past,
                        NOW
                )
        );
    }

    @Test
    void shouldRejectFutureOperationDate() {

        assertThrows(
                FinancialDomainException.class,
                () -> FinancialExpenseOperationValidator.resolveOccurredAt(
                        NOW.plusSeconds(1),
                        NOW
                )
        );
    }

    @Test
    void shouldRejectReversalBeforePayment() {

        assertThrows(
                FinancialDomainException.class,
                () -> FinancialExpenseOperationValidator.validateReversalDate(
                        NOW,
                        NOW.minusSeconds(1)
                )
        );
    }

    @Test
    void shouldAcceptReversalAtPaymentTime() {

        assertDoesNotThrow(() ->
                FinancialExpenseOperationValidator.validateReversalDate(
                        NOW,
                        NOW
                )
        );
    }

    @Test
    void shouldAcceptReversalAfterPayment() {

        assertDoesNotThrow(() ->
                FinancialExpenseOperationValidator.validateReversalDate(
                        NOW,
                        NOW.plusSeconds(3600)
                )
        );
    }
}
