package com.spaflow.financial.integration;

import com.spaflow.financial.application.exception.FinancialApplicationException;
import com.spaflow.financial.application.port.in.FinancialUseCase;
import com.spaflow.financial.application.port.out.FinancialDiscountAuditRepositoryPort;
import com.spaflow.financial.application.port.out.FinancialPaymentRepositoryPort;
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

import static com.spaflow.financial.application.exception.FinancialApplicationException.Code.IDEMPOTENCY_CONFLICT;
import static org.assertj.core.api.Assertions.assertThat;

class FinancialAdvancedConcurrencyIntegrationTest
        extends CatalogVisibilityHttpIntegrationTestSupport {

    @Autowired
    private FinancialUseCase financial;

    @Autowired
    private FinancialPaymentRepositoryPort payments;

    @Autowired
    private FinancialDiscountAuditRepositoryPort discounts;

    private Money money(String value) {

        return Money.of(
                new BigDecimal(value)
        );
    }

    private String key() {

        return UUID.randomUUID().toString();
    }

    private FinancialReceivable createReceivable(
            Fixture fixture
    ) throws Exception {

        var booking = createPublicBooking(fixture);

        int updated = jdbc.update(
                """
                        UPDATE appointments
                        SET status = 'CONFIRMED',
                            updated_at = NOW()
                        WHERE tenant_id = ?
                          AND id = ?
                          AND status = 'PENDING_CONFIRMATION'
                        """,
                fixture.tenantId(),
                booking.bookingId()
        );

        assertThat(updated).isEqualTo(1);

        return financial.createReceivable(
                fixture.tenantId(),
                booking.bookingId()
        ).value();
    }

    private FinancialUseCase.PaymentCommand payment(
            FinancialReceivable receivable,
            UUID actorId,
            String amount,
            String key
    ) {

        return new FinancialUseCase.PaymentCommand(
                receivable.tenantId(),
                receivable.id(),
                actorId,
                money(amount),
                PaymentMethod.PIX,
                null,
                null,
                key
        );
    }

    private FinancialUseCase.DiscountCommand discount(
            FinancialReceivable receivable,
            String amount,
            String key
    ) {

        return new FinancialUseCase.DiscountCommand(
                receivable.tenantId(),
                receivable.id(),
                managerA,
                money(amount),
                "Desconto concorrente",
                key
        );
    }

    @Test
    void shouldPreventConcurrentDiscountAndOverpayment()
            throws Exception {

        var receivable = createReceivable(tenantA);

        var payment = payment(
                receivable,
                managerA,
                "140.00",
                key()
        );

        var discount = discount(
                receivable,
                "20.00",
                key()
        );

        var results = race(
                () -> attempt(() ->
                        financial.registerPayment(payment)
                ),
                () -> attempt(() ->
                        financial.applyDiscount(discount)
                )
        );

        assertThat(results)
                .containsExactlyInAnyOrder(
                        "SUCCESS",
                        "DOMAIN_REJECTED"
                );

        var details = financial.getReceivable(
                receivable.tenantId(),
                receivable.id()
        );

        assertThat(
                details.balance().netPaid().amount()
        ).isLessThanOrEqualTo(
                details.balance().netAmount().amount()
        );

        assertThat(details.receivable().version())
                .isEqualTo(1);
    }

    @Test
    void shouldPersistOnlyOneConcurrentIdempotentDiscount()
            throws Exception {

        var receivable = createReceivable(tenantA);

        var command = discount(
                receivable,
                "20.00",
                key()
        );

        var results = race(
                () -> financial.applyDiscount(command),
                () -> financial.applyDiscount(command)
        );

        assertThat(results.get(0).value().id())
                .isEqualTo(
                        results.get(1).value().id()
                );

        assertThat(
                results.stream()
                        .filter(result -> !result.replayed())
                        .count()
        ).isEqualTo(1);

        assertThat(
                discounts.findByReceivableId(
                        receivable.tenantId(),
                        receivable.id()
                )
        ).hasSize(1);
    }

    @Test
    void shouldRejectSameKeyAcrossDifferentReceivables()
            throws Exception {

        var first = createReceivable(tenantA);

        var anotherFixture = createFixture();

        // Cria outro agendamento no mesmo tenant utilizando
        // uma fixture independente de agenda.
        var secondBooking = createPublicBooking(
                new Fixture(
                        tenantA.tenantId(),
                        tenantA.slug(),
                        tenantA.serviceId(),
                        tenantA.professionalId(),
                        tenantA.start().plusSeconds(7200)
                )
        );

        int updated = jdbc.update(
                """
                        UPDATE appointments
                        SET status = 'CONFIRMED',
                            updated_at = NOW()
                        WHERE tenant_id = ?
                          AND id = ?
                          AND status = 'PENDING_CONFIRMATION'
                        """,
                tenantA.tenantId(),
                secondBooking.bookingId()
        );

        assertThat(updated).isEqualTo(1);

        var second = financial.createReceivable(
                tenantA.tenantId(),
                secondBooking.bookingId()
        ).value();

        String sharedKey = key();

        var results = race(
                () -> attempt(() ->
                        financial.registerPayment(
                                payment(
                                        first,
                                        managerA,
                                        "50.00",
                                        sharedKey
                                )
                        )
                ),
                () -> attempt(() ->
                        financial.registerPayment(
                                payment(
                                        second,
                                        managerA,
                                        "50.00",
                                        sharedKey
                                )
                        )
                )
        );

        assertThat(results)
                .containsExactlyInAnyOrder(
                        "SUCCESS",
                        "IDEMPOTENCY_CONFLICT"
                );

        int total =
                payments.findByReceivableId(
                        first.tenantId(),
                        first.id()
                ).size()
                        +
                        payments.findByReceivableId(
                                second.tenantId(),
                                second.id()
                        ).size();

        assertThat(total).isEqualTo(1);
    }

    @Test
    void shouldAllowSameIdempotencyKeyAcrossTenants()
            throws Exception {

        var first = createReceivable(tenantA);

        var second = createReceivable(tenantB);

        String sharedKey = key();

        var results = race(
                () -> financial.registerPayment(
                        payment(
                                first,
                                managerA,
                                "50.00",
                                sharedKey
                        )
                ),
                () -> financial.registerPayment(
                        payment(
                                second,
                                managerB,
                                "50.00",
                                sharedKey
                        )
                )
        );

        assertThat(results.get(0).replayed())
                .isFalse();

        assertThat(results.get(1).replayed())
                .isFalse();

        assertThat(results.get(0).value().id())
                .isNotEqualTo(
                        results.get(1).value().id()
                );

        assertThat(results.get(0).value().tenantId())
                .isEqualTo(tenantA.tenantId());

        assertThat(results.get(1).value().tenantId())
                .isEqualTo(tenantB.tenantId());
    }

    private String attempt(Runnable operation) {

        try {

            operation.run();

            return "SUCCESS";

        } catch (FinancialDomainException exception) {

            return "DOMAIN_REJECTED";

        } catch (FinancialApplicationException exception) {

            if (exception.getCode() == IDEMPOTENCY_CONFLICT) {

                return "IDEMPOTENCY_CONFLICT";
            }

            throw exception;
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
                    synchronizedTask(
                            first,
                            ready,
                            start
                    )
            );

            var secondFuture = executor.submit(
                    synchronizedTask(
                            second,
                            ready,
                            start
                    )
            );

            assertThat(
                    ready.await(
                            10,
                            TimeUnit.SECONDS
                    )
            ).isTrue();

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

            if (!start.await(
                    10,
                    TimeUnit.SECONDS
            )) {

                throw new IllegalStateException(
                        "Timeout na sincronização financeira."
                );
            }

            return task.call();
        };
    }
}
