package com.spaflow.financial.domain;

import com.spaflow.financial.domain.exception.FinancialDomainException;
import com.spaflow.financial.domain.model.CashFlowMovement;
import com.spaflow.financial.domain.model.CashFlowMovementType;
import com.spaflow.financial.domain.model.Money;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CashFlowMovementTest {

    @Test
    void customerPaymentMustBeInflow() {

        CashFlowMovement movement = movement(
                CashFlowMovementType.CUSTOMER_PAYMENT,
                "150.00"
        );

        assertTrue(movement.isInflow());

        assertEquals(
                new BigDecimal("150.00"),
                movement.signedAmount()
        );
    }

    @Test
    void customerRefundMustBeOutflow() {

        CashFlowMovement movement = movement(
                CashFlowMovementType.CUSTOMER_REFUND,
                "50.00"
        );

        assertFalse(movement.isInflow());

        assertEquals(
                new BigDecimal("-50.00"),
                movement.signedAmount()
        );
    }

    @Test
    void expensePaymentMustBeOutflow() {

        CashFlowMovement movement = movement(
                CashFlowMovementType.EXPENSE_PAYMENT,
                "100.00"
        );

        assertFalse(movement.isInflow());

        assertEquals(
                new BigDecimal("-100.00"),
                movement.signedAmount()
        );
    }

    @Test
    void expenseReversalMustBeInflow() {

        CashFlowMovement movement = movement(
                CashFlowMovementType.EXPENSE_REVERSAL,
                "25.00"
        );

        assertTrue(movement.isInflow());

        assertEquals(
                new BigDecimal("25.00"),
                movement.signedAmount()
        );
    }

    @Test
    void shouldRejectZeroAmount() {

        assertThrows(
                FinancialDomainException.class,
                () -> movement(
                        CashFlowMovementType.EXPENSE_PAYMENT,
                        "0.00"
                )
        );
    }

    @Test
    void shouldRejectMissingTenant() {

        assertThrows(
                NullPointerException.class,
                () -> new CashFlowMovement(
                        UUID.randomUUID(),
                        null,
                        CashFlowMovementType.CUSTOMER_PAYMENT,
                        UUID.randomUUID(),
                        Money.of(new BigDecimal("10.00")),
                        Instant.now()
                )
        );
    }

    @Test
    void shouldRejectMissingReference() {

        assertThrows(
                NullPointerException.class,
                () -> new CashFlowMovement(
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        CashFlowMovementType.CUSTOMER_PAYMENT,
                        null,
                        Money.of(new BigDecimal("10.00")),
                        Instant.now()
                )
        );
    }

    @Test
    void shouldRejectMissingOccurrenceDate() {

        assertThrows(
                NullPointerException.class,
                () -> new CashFlowMovement(
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        CashFlowMovementType.CUSTOMER_PAYMENT,
                        UUID.randomUUID(),
                        Money.of(new BigDecimal("10.00")),
                        null
                )
        );
    }

    private CashFlowMovement movement(
            CashFlowMovementType type,
            String amount
    ) {

        return new CashFlowMovement(
                UUID.randomUUID(),
                UUID.randomUUID(),
                type,
                UUID.randomUUID(),
                Money.of(new BigDecimal(amount)),
                Instant.now()
        );
    }
}
