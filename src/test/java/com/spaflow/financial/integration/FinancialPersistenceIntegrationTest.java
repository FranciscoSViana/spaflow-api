package com.spaflow.financial.integration;

import com.spaflow.financial.application.port.out.FinancialPaymentRepositoryPort;
import com.spaflow.financial.application.port.out.FinancialReceivableRepositoryPort;
import com.spaflow.financial.application.port.out.FinancialRefundRepositoryPort;
import com.spaflow.financial.domain.model.*;
import com.spaflow.shared.support.CatalogVisibilityHttpIntegrationTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.IllegalTransactionStateException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FinancialPersistenceIntegrationTest
        extends CatalogVisibilityHttpIntegrationTestSupport {

    @Autowired
    private FinancialReceivableRepositoryPort receivables;

    @Autowired
    private FinancialPaymentRepositoryPort payments;

    @Autowired
    private FinancialRefundRepositoryPort refunds;

    private static final Instant NOW =
            Instant.now().truncatedTo(ChronoUnit.MICROS);

    private Money money(String amount) {

        return Money.of(new BigDecimal(amount));
    }

    private FinancialReceivable create() throws Exception {

        var booking = createPublicBooking(tenantA);

        var value = FinancialReceivable.create(
                tenantA.tenantId(),
                booking.bookingId(),
                money("150.00"),
                NOW
        );

        receivables.insert(value);

        return value;
    }

    private FinancialPayment payment(
            FinancialReceivable receivable,
            String key
    ) {

        return FinancialPayment.createManual(
                receivable.tenantId(),
                receivable.id(),
                money("60.00"),
                PaymentMethod.PIX,
                key,
                "a".repeat(64),
                null,
                NOW,
                managerA,
                NOW
        );
    }

    @Test
    void roundTripAndTenantIsolation() throws Exception {

        var receivable = create();

        assertThat(
                receivables.findById(
                        receivable.tenantId(),
                        receivable.id()
                )
        ).contains(receivable);

        assertThat(
                receivables.findByAppointmentId(
                        receivable.tenantId(),
                        receivable.appointmentId()
                )
        ).contains(receivable);

        assertThat(
                receivables.findById(
                        tenantB.tenantId(),
                        receivable.id()
                )
        ).isEmpty();

        assertThat(
                receivables.findByAppointmentId(
                        tenantB.tenantId(),
                        receivable.appointmentId()
                )
        ).isEmpty();

        var crossTenantReceivable =
                FinancialReceivable.create(
                        tenantB.tenantId(),
                        receivable.appointmentId(),
                        money("150.00"),
                        NOW
                );

        assertThatThrownBy(
                () -> receivables.insert(crossTenantReceivable)
        ).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void lockAndOptimisticVersion() throws Exception {

        var receivable = create();

        assertThatThrownBy(
                () -> receivables.findByIdForUpdate(
                        receivable.tenantId(),
                        receivable.id()
                )
        ).isInstanceOf(IllegalTransactionStateException.class);

        transactions.executeWithoutResult(status -> {

            assertThat(
                    receivables.findByIdForUpdate(
                            receivable.tenantId(),
                            receivable.id()
                    )
            ).contains(receivable);

            assertThat(
                    receivables.findByIdForUpdate(
                            tenantB.tenantId(),
                            receivable.id()
                    )
            ).isEmpty();

            var updated = receivable.applyDiscount(
                    money("10.00"),
                    Money.ZERO,
                    Money.ZERO,
                    NOW.plusSeconds(1)
            );

            assertThat(
                    receivables.update(updated, 0)
            ).isTrue();

            assertThat(
                    receivables.update(updated, 0)
            ).isFalse();
        });

        var persisted = receivables.findById(
                receivable.tenantId(),
                receivable.id()
        ).orElseThrow();

        assertThat(persisted.version())
                .isEqualTo(1);
    }

    @Test
    void paymentAndRefundRoundTripAndSums() throws Exception {

        var receivable = create();

        var payment = payment(
                receivable,
                "payment-" + UUID.randomUUID()
        );

        var refund = FinancialRefund.createManual(
                receivable.tenantId(),
                payment.id(),
                money("20.00"),
                "Teste de estorno parcial",
                "refund-" + UUID.randomUUID(),
                "b".repeat(64),
                NOW,
                managerA,
                NOW
        );

        transactions.executeWithoutResult(status -> {

            receivables.findByIdForUpdate(
                    receivable.tenantId(),
                    receivable.id()
            ).orElseThrow();

            payments.insert(payment);

            refunds.insert(refund);

            var reconciled = receivable.reconcile(
                    money("60.00"),
                    money("20.00"),
                    NOW.plusSeconds(1)
            );

            assertThat(
                    receivables.update(reconciled, 0)
            ).isTrue();
        });

        assertThat(
                payments.findById(
                        receivable.tenantId(),
                        payment.id()
                )
        ).contains(payment);

        assertThat(
                payments.findByIdempotencyKey(
                        receivable.tenantId(),
                        payment.idempotencyKey()
                )
        ).contains(payment);

        assertThat(
                payments.findByReceivableId(
                        receivable.tenantId(),
                        receivable.id()
                )
        ).containsExactly(payment);

        assertThat(
                refunds.findById(
                        receivable.tenantId(),
                        refund.id()
                )
        ).contains(refund);

        assertThat(
                refunds.findByIdempotencyKey(
                        receivable.tenantId(),
                        refund.idempotencyKey()
                )
        ).contains(refund);

        assertThat(
                refunds.findByPaymentId(
                        receivable.tenantId(),
                        payment.id()
                )
        ).containsExactly(refund);

        assertThat(
                payments.sumByReceivableId(
                        receivable.tenantId(),
                        receivable.id()
                )
        ).isEqualByComparingTo("60.00");

        assertThat(
                refunds.sumByPaymentId(
                        receivable.tenantId(),
                        payment.id()
                )
        ).isEqualByComparingTo("20.00");

        assertThat(
                refunds.sumByReceivableId(
                        receivable.tenantId(),
                        receivable.id()
                )
        ).isEqualByComparingTo("20.00");

        // Isolamento multi-tenant dos pagamentos.

        assertThat(
                payments.findById(
                        tenantB.tenantId(),
                        payment.id()
                )
        ).isEmpty();

        assertThat(
                payments.findByIdempotencyKey(
                        tenantB.tenantId(),
                        payment.idempotencyKey()
                )
        ).isEmpty();

        assertThat(
                payments.findByReceivableId(
                        tenantB.tenantId(),
                        receivable.id()
                )
        ).isEmpty();

        // Isolamento multi-tenant dos estornos.

        assertThat(
                refunds.findById(
                        tenantB.tenantId(),
                        refund.id()
                )
        ).isEmpty();

        assertThat(
                refunds.findByIdempotencyKey(
                        tenantB.tenantId(),
                        refund.idempotencyKey()
                )
        ).isEmpty();

        assertThat(
                refunds.findByPaymentId(
                        tenantB.tenantId(),
                        payment.id()
                )
        ).isEmpty();

        // Isolamento multi-tenant dos somatórios.

        assertThat(
                payments.sumByReceivableId(
                        tenantB.tenantId(),
                        receivable.id()
                )
        ).isEqualByComparingTo("0.00");

        assertThat(
                refunds.sumByPaymentId(
                        tenantB.tenantId(),
                        payment.id()
                )
        ).isEqualByComparingTo("0.00");

        assertThat(
                refunds.sumByReceivableId(
                        tenantB.tenantId(),
                        receivable.id()
                )
        ).isEqualByComparingTo("0.00");
    }

    @Test
    void duplicatePaymentKeyRejected() throws Exception {

        var receivable = create();

        var key = "payment-" + UUID.randomUUID();

        var firstPayment = payment(receivable, key);

        var duplicatePayment = payment(receivable, key);

        payments.insert(firstPayment);

        assertThatThrownBy(
                () -> payments.insert(duplicatePayment)
        ).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void rollbackRemovesPayment() throws Exception {

        var receivable = create();

        var payment = payment(
                receivable,
                "payment-" + UUID.randomUUID()
        );

        transactions.executeWithoutResult(status -> {

            receivables.findByIdForUpdate(
                    receivable.tenantId(),
                    receivable.id()
            ).orElseThrow();

            payments.insert(payment);

            status.setRollbackOnly();
        });

        assertThat(
                payments.findById(
                        receivable.tenantId(),
                        payment.id()
                )
        ).isEmpty();

        assertThat(
                payments.sumByReceivableId(
                        receivable.tenantId(),
                        receivable.id()
                )
        ).isEqualByComparingTo("0.00");
    }
}
