package com.spaflow.financial.application;

import com.spaflow.financial.application.usecase.FinancialExpenseOperationValidator;
import com.spaflow.financial.domain.exception.FinancialDomainException;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class FinancialExpenseTemporalPrecisionTest {

    private static final Instant NOW =
            Instant.parse(
                    "2026-12-09T15:00:00.123456789Z"
            );

    private static final Instant NORMALIZED_NOW =
            Instant.parse(
                    "2026-12-09T15:00:00.123456Z"
            );

    @Test
    void shouldNormalizeNanosecondsToMicroseconds() {

        assertEquals(
                NORMALIZED_NOW,
                FinancialExpenseOperationValidator
                        .normalizeInstant(NOW)
        );
    }

    @Test
    void shouldPreserveMicrosecondPrecision() {

        assertEquals(
                NORMALIZED_NOW,
                FinancialExpenseOperationValidator
                        .normalizeInstant(NORMALIZED_NOW)
        );
    }

    @Test
    void shouldPreserveNullDuringNormalization() {

        assertNull(
                FinancialExpenseOperationValidator
                        .normalizeInstant(null)
        );
    }

    @Test
    void shouldNormalizeDefaultOperationTime() {

        assertEquals(
                NORMALIZED_NOW,
                FinancialExpenseOperationValidator
                        .resolveOccurredAt(null, NOW)
        );
    }

    @Test
    void shouldNormalizeExplicitOperationTime() {

        assertEquals(
                NORMALIZED_NOW,
                FinancialExpenseOperationValidator
                        .resolveOccurredAt(NOW, NOW)
        );
    }

    @Test
    void shouldNormalizePastOperationTime() {

        Instant requested = Instant.parse(
                "2026-12-09T14:59:59.987654999Z"
        );

        Instant expected = Instant.parse(
                "2026-12-09T14:59:59.987654Z"
        );

        assertEquals(
                expected,
                FinancialExpenseOperationValidator
                        .resolveOccurredAt(requested, NOW)
        );
    }

    @Test
    void shouldAcceptSameMicrosecond() {

        Instant requested = Instant.parse(
                "2026-12-09T15:00:00.123456999Z"
        );

        assertEquals(
                NORMALIZED_NOW,
                FinancialExpenseOperationValidator
                        .resolveOccurredAt(
                                requested,
                                NORMALIZED_NOW
                        )
        );
    }

    @Test
    void shouldRejectFutureMicrosecond() {

        Instant requested =
                NORMALIZED_NOW.plusNanos(1_000);

        assertThrows(
                FinancialDomainException.class,
                () -> FinancialExpenseOperationValidator
                        .resolveOccurredAt(requested, NOW)
        );
    }

    @Test
    void shouldRejectMissingCurrentTime() {

        assertThrows(
                FinancialDomainException.class,
                () -> FinancialExpenseOperationValidator
                        .resolveOccurredAt(NOW, null)
        );
    }

    @Test
    void shouldAcceptReversalAtSameMicrosecond() {

        assertDoesNotThrow(
                () -> FinancialExpenseOperationValidator
                        .validateReversalDate(
                                NOW,
                                NORMALIZED_NOW
                        )
        );
    }

    @Test
    void shouldRejectReversalOneMicrosecondBeforePayment() {

        Instant reversal =
                NORMALIZED_NOW.minusNanos(1_000);

        assertThrows(
                FinancialDomainException.class,
                () -> FinancialExpenseOperationValidator
                        .validateReversalDate(
                                NOW,
                                reversal
                        )
        );
    }

    @Test
    void shouldAcceptReversalOneMicrosecondAfterPayment() {

        Instant reversal =
                NORMALIZED_NOW.plusNanos(1_000);

        assertDoesNotThrow(
                () -> FinancialExpenseOperationValidator
                        .validateReversalDate(
                                NOW,
                                reversal
                        )
        );
    }

    @Test
    void shouldRejectMissingPaymentDate() {

        assertThrows(
                FinancialDomainException.class,
                () -> FinancialExpenseOperationValidator
                        .validateReversalDate(null, NOW)
        );
    }

    @Test
    void shouldRejectMissingReversalDate() {

        assertThrows(
                FinancialDomainException.class,
                () -> FinancialExpenseOperationValidator
                        .validateReversalDate(NOW, null)
        );
    }
}
