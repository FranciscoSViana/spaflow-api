package com.spaflow.financial.integration;

import com.spaflow.financial.application.port.in.FinancialUseCase;
import com.spaflow.financial.application.port.out.FinancialPaymentRepositoryPort;
import com.spaflow.financial.application.port.out.FinancialRefundRepositoryPort;
import com.spaflow.financial.domain.exception.FinancialDomainException;
import com.spaflow.financial.domain.model.FinancialReceivable;
import com.spaflow.financial.domain.model.Money;
import com.spaflow.financial.domain.model.PaymentMethod;
import com.spaflow.shared.support.CatalogVisibilityHttpIntegrationTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class FinancialConcurrencyIntegrationTest
        extends CatalogVisibilityHttpIntegrationTestSupport {

    @Autowired
    private FinancialUseCase financial;

    @Autowired
    private FinancialPaymentRepositoryPort payments;

    @Autowired
    private FinancialRefundRepositoryPort refunds;

    private Money money(String value) {

        return Money.of(new BigDecimal(value));
    }

    private String key() {

        return UUID.randomUUID().toString();
    }

    private FinancialReceivable createReceivable()
            throws Exception {

        var booking = createPublicBooking(tenantA);

        int updated = jdbc.update("""
                        UPDATE appointments
                        SET status = 'CONFIRMED',
                            updated_at = NOW()
                        WHERE tenant_id = ?
                          AND id = ?
                          AND status = 'PENDING_CONFIRMATION'
                        """,
                tenantA.tenantId(),
                booking.bookingId()
        );

        assertThat(updated).isEqualTo(1);

        return financial.createReceivable(
                tenantA.tenantId(),
                booking.bookingId()
        ).value();
    }

    private FinancialUseCase.PaymentCommand payment(
            FinancialReceivable receivable,
            String amount,
            String key
    ) {

        return new FinancialUseCase.PaymentCommand(
                receivable.tenantId(),
                receivable.id(),
                managerA,
                money(amount),
                PaymentMethod.PIX,
                null,
                null,
                key
        );
    }

    private FinancialUseCase.RefundCommand refund(
            UUID paymentId,
            String amount,
            String key
    ) {

        return new FinancialUseCase.RefundCommand(
                tenantA.tenantId(),
                paymentId,
                managerA,
                money(amount),
                "Estorno concorrente",
                null,
                key
        );
    }

    @Test
    void shouldPersistOnlyOneConcurrentIdempotentPayment()
            throws Exception {

        var receivable = createReceivable();

        var command = payment(
                receivable,
                "100.00",
                key()
        );

        var results = race(
                () -> financial.registerPayment(command),
                () -> financial.registerPayment(command)
        );

        assertThat(results.get(0).value().id())
                .isEqualTo(results.get(1).value().id());

        assertThat(
                results.stream()
                        .filter(result -> !result.replayed())
                        .count()
        ).isEqualTo(1);

        assertThat(
                payments.findByReceivableId(
                        receivable.tenantId(),
                        receivable.id()
                )
        ).hasSize(1);
    }

    @Test
    void shouldPreventConcurrentOverpayment()
            throws Exception {

        var receivable = createReceivable();

        var first = payment(
                receivable,
                "100.00",
                key()
        );

        var second = payment(
                receivable,
                "100.00",
                key()
        );

        var results = race(
                () -> attempt(() ->
                        financial.registerPayment(first)
                ),
                () -> attempt(() ->
                        financial.registerPayment(second)
                )
        );

        assertThat(results)
                .containsExactlyInAnyOrder(true, false);

        assertThat(
                payments.sumByReceivableId(
                        receivable.tenantId(),
                        receivable.id()
                )
        ).isEqualByComparingTo("100.00");
    }

    @Test
    void shouldPersistOnlyOneConcurrentIdempotentRefund()
            throws Exception {

        var receivable = createReceivable();

        var payment = financial.registerPayment(
                payment(receivable, "100.00", key())
        ).value();

        var command = refund(
                payment.id(),
                "50.00",
                key()
        );

        var results = race(
                () -> financial.registerRefund(command),
                () -> financial.registerRefund(command)
        );

        assertThat(results.get(0).value().id())
                .isEqualTo(results.get(1).value().id());

        assertThat(
                results.stream()
                        .filter(result -> !result.replayed())
                        .count()
        ).isEqualTo(1);

        assertThat(
                refunds.findByPaymentId(
                        receivable.tenantId(),
                        payment.id()
                )
        ).hasSize(1);
    }

    @Test
    void shouldPreventConcurrentExcessiveRefund()
            throws Exception {

        var receivable = createReceivable();

        var payment = financial.registerPayment(
                payment(receivable, "100.00", key())
        ).value();

        var first = refund(
                payment.id(),
                "60.00",
                key()
        );

        var second = refund(
                payment.id(),
                "60.00",
                key()
        );

        var results = race(
                () -> attempt(() ->
                        financial.registerRefund(first)
                ),
                () -> attempt(() ->
                        financial.registerRefund(second)
                )
        );

        assertThat(results)
                .containsExactlyInAnyOrder(true, false);

        assertThat(
                refunds.sumByPaymentId(
                        receivable.tenantId(),
                        payment.id()
                )
        ).isEqualByComparingTo("60.00");
    }

    @Test
    void shouldCreateOnlyOneConcurrentReceivable()
            throws Exception {

        var booking = createPublicBooking(tenantA);

        int updated = jdbc.update("""
                        UPDATE appointments
                        SET status = 'CONFIRMED',
                            updated_at = NOW()
                        WHERE tenant_id = ?
                          AND id = ?
                          AND status = 'PENDING_CONFIRMATION'
                        """,
                tenantA.tenantId(),
                booking.bookingId()
        );

        assertThat(updated).isEqualTo(1);

        var results = race(
                () -> financial.createReceivable(
                        tenantA.tenantId(),
                        booking.bookingId()
                ),
                () -> financial.createReceivable(
                        tenantA.tenantId(),
                        booking.bookingId()
                )
        );

        assertThat(results.get(0).value().id())
                .isEqualTo(results.get(1).value().id());

        assertThat(
                results.stream()
                        .filter(result -> !result.replayed())
                        .count()
        ).isEqualTo(1);
    }

    private boolean attempt(Runnable operation) {

        try {

            operation.run();

            return true;

        } catch (FinancialDomainException exception) {

            return false;
        }
    }

    private <T> List<T> race(
            Callable<T> first,
            Callable<T> second
    ) throws Exception {

        var executor = Executors.newFixedThreadPool(2);

        var ready = new CountDownLatch(2);

        var start = new CountDownLatch(1);

        try {

            var firstFuture = executor.submit(
                    synchronizedTask(first, ready, start)
            );

            var secondFuture = executor.submit(
                    synchronizedTask(second, ready, start)
            );

            assertThat(
                    ready.await(10, TimeUnit.SECONDS)
            ).isTrue();

            start.countDown();

            return List.of(
                    firstFuture.get(30, TimeUnit.SECONDS),
                    secondFuture.get(30, TimeUnit.SECONDS)
            );

        } finally {

            start.countDown();

            executor.shutdownNow();

            executor.awaitTermination(
                    10,
                    TimeUnit.SECONDS
            );
        }
    }

    private <T> Callable<T> synchronizedTask(
            Callable<T> task,
            CountDownLatch ready,
            CountDownLatch start
    ) {

        return () -> {

            ready.countDown();

            if (!start.await(10, TimeUnit.SECONDS)) {

                throw new IllegalStateException(
                        "Timeout na sincronização concorrente."
                );
            }

            return task.call();
        };
    }
}
