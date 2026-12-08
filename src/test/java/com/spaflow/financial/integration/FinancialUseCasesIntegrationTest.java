package com.spaflow.financial.integration;

import com.spaflow.financial.application.exception.FinancialApplicationException;
import com.spaflow.financial.application.port.in.FinancialUseCase;
import com.spaflow.financial.application.port.out.FinancialDiscountAuditRepositoryPort;
import com.spaflow.financial.application.port.out.FinancialPaymentRepositoryPort;
import com.spaflow.financial.application.port.out.FinancialRefundRepositoryPort;
import com.spaflow.financial.domain.exception.FinancialDomainException;
import com.spaflow.financial.domain.model.FinancialReceivable;
import com.spaflow.financial.domain.model.Money;
import com.spaflow.financial.domain.model.PaymentMethod;
import com.spaflow.financial.domain.model.ReceivableStatus;
import com.spaflow.shared.support.CatalogVisibilityHttpIntegrationTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.util.UUID;

import static com.spaflow.financial.application.exception.FinancialApplicationException.Code.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FinancialUseCasesIntegrationTest
        extends CatalogVisibilityHttpIntegrationTestSupport {

    @Autowired
    private FinancialUseCase financial;

    @Autowired
    private FinancialPaymentRepositoryPort payments;

    @Autowired
    private FinancialRefundRepositoryPort refunds;

    @Autowired
    private FinancialDiscountAuditRepositoryPort discounts;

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
                "Estorno de homologação",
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
                "Desconto de homologação",
                key
        );
    }

    @Test
    void shouldCreateReceivableFromBookingSnapshot()
            throws Exception {

        var receivable = createReceivable();

        assertThat(receivable.originalAmount())
                .isEqualTo(money("150.00"));

        assertThat(receivable.status())
                .isEqualTo(ReceivableStatus.OPEN);
    }

    @Test
    void shouldReplayReceivableCreation()
            throws Exception {

        var receivable = createReceivable();

        var result = financial.createReceivable(
                receivable.tenantId(),
                receivable.appointmentId()
        );

        assertThat(result.replayed()).isTrue();

        assertThat(result.value().id())
                .isEqualTo(receivable.id());
    }

    @Test
    void shouldRejectPendingBooking()
            throws Exception {

        var booking = createPublicBooking(tenantA);

        assertThatThrownBy(() ->
                financial.createReceivable(
                        tenantA.tenantId(),
                        booking.bookingId()
                )
        ).isInstanceOfSatisfying(
                FinancialApplicationException.class,
                exception -> assertThat(exception.getCode())
                        .isEqualTo(BOOKING_NOT_ELIGIBLE)
        );
    }

    @Test
    void shouldRejectCrossTenantBooking()
            throws Exception {

        var booking = createPublicBooking(tenantA);

        assertThatThrownBy(() ->
                financial.createReceivable(
                        tenantB.tenantId(),
                        booking.bookingId()
                )
        ).isInstanceOfSatisfying(
                FinancialApplicationException.class,
                exception -> assertThat(exception.getCode())
                        .isEqualTo(BOOKING_NOT_FOUND)
        );
    }

    @Test
    void shouldRegisterPartialPayment()
            throws Exception {

        var receivable = createReceivable();

        var result = financial.registerPayment(
                payment(receivable, "50.00", key())
        );

        assertThat(result.replayed()).isFalse();

        var details = financial.getReceivable(
                receivable.tenantId(),
                receivable.id()
        );

        assertThat(details.balance().netPaid())
                .isEqualTo(money("50.00"));

        assertThat(details.balance().outstandingAmount())
                .isEqualTo(money("100.00"));

        assertThat(details.receivable().status())
                .isEqualTo(ReceivableStatus.PARTIALLY_PAID);
    }

    @Test
    void shouldRegisterFullPayment()
            throws Exception {

        var receivable = createReceivable();

        financial.registerPayment(
                payment(receivable, "150.00", key())
        );

        var details = financial.getReceivable(
                receivable.tenantId(),
                receivable.id()
        );

        assertThat(details.balance().outstandingAmount())
                .isEqualTo(Money.ZERO);

        assertThat(details.receivable().status())
                .isEqualTo(ReceivableStatus.PAID);
    }

    @Test
    void shouldRejectOverpayment()
            throws Exception {

        var receivable = createReceivable();

        assertThatThrownBy(() ->
                financial.registerPayment(
                        payment(receivable, "151.00", key())
                )
        ).isInstanceOf(FinancialDomainException.class);

        assertThat(
                payments.findByReceivableId(
                        receivable.tenantId(),
                        receivable.id()
                )
        ).isEmpty();
    }

    @Test
    void shouldReplayPaymentWithoutDuplicatingMovement()
            throws Exception {

        var receivable = createReceivable();

        var command = payment(
                receivable,
                "50.00",
                key()
        );

        var first = financial.registerPayment(command);

        var second = financial.registerPayment(command);

        assertThat(first.replayed()).isFalse();

        assertThat(second.replayed()).isTrue();

        assertThat(second.value().id())
                .isEqualTo(first.value().id());

        assertThat(
                payments.findByReceivableId(
                        receivable.tenantId(),
                        receivable.id()
                )
        ).hasSize(1);
    }

    @Test
    void shouldRejectPaymentIdempotencyConflict()
            throws Exception {

        var receivable = createReceivable();

        String key = key();

        financial.registerPayment(
                payment(receivable, "50.00", key)
        );

        assertThatThrownBy(() ->
                financial.registerPayment(
                        payment(receivable, "60.00", key)
                )
        ).isInstanceOfSatisfying(
                FinancialApplicationException.class,
                exception -> assertThat(exception.getCode())
                        .isEqualTo(IDEMPOTENCY_CONFLICT)
        );
    }

    @Test
    void shouldApplyAuditedDiscount()
            throws Exception {

        var receivable = createReceivable();

        var result = financial.applyDiscount(
                discount(receivable, "20.00", key())
        );

        assertThat(result.value().previousDiscount())
                .isEqualTo(Money.ZERO);

        assertThat(result.value().newDiscount())
                .isEqualTo(money("20.00"));

        assertThat(result.value().createdBy())
                .isEqualTo(managerA);

        var details = financial.getReceivable(
                receivable.tenantId(),
                receivable.id()
        );

        assertThat(details.balance().netAmount())
                .isEqualTo(money("130.00"));

        assertThat(
                discounts.findByReceivableId(
                        receivable.tenantId(),
                        receivable.id()
                )
        ).hasSize(1);
    }

    @Test
    void shouldReplayDiscountWithoutDuplicatingAudit()
            throws Exception {

        var receivable = createReceivable();

        var command = discount(
                receivable,
                "20.00",
                key()
        );

        var first = financial.applyDiscount(command);

        var second = financial.applyDiscount(command);

        assertThat(second.replayed()).isTrue();

        assertThat(second.value().id())
                .isEqualTo(first.value().id());

        assertThat(
                discounts.findByReceivableId(
                        receivable.tenantId(),
                        receivable.id()
                )
        ).hasSize(1);
    }

    @Test
    void shouldRejectDiscountBelowReceivedAmount()
            throws Exception {

        var receivable = createReceivable();

        financial.registerPayment(
                payment(receivable, "140.00", key())
        );

        assertThatThrownBy(() ->
                financial.applyDiscount(
                        discount(receivable, "20.00", key())
                )
        ).isInstanceOf(FinancialDomainException.class);

        assertThat(
                discounts.findByReceivableId(
                        receivable.tenantId(),
                        receivable.id()
                )
        ).isEmpty();
    }

    @Test
    void shouldRegisterPartialRefund()
            throws Exception {

        var receivable = createReceivable();

        var payment = financial.registerPayment(
                payment(receivable, "150.00", key())
        ).value();

        financial.registerRefund(
                refund(payment.id(), "30.00", key())
        );

        var details = financial.getReceivable(
                receivable.tenantId(),
                receivable.id()
        );

        assertThat(details.balance().netPaid())
                .isEqualTo(money("120.00"));

        assertThat(details.balance().outstandingAmount())
                .isEqualTo(money("30.00"));

        assertThat(details.receivable().status())
                .isEqualTo(ReceivableStatus.PARTIALLY_PAID);
    }

    @Test
    void shouldRegisterFullRefund()
            throws Exception {

        var receivable = createReceivable();

        var payment = financial.registerPayment(
                payment(receivable, "150.00", key())
        ).value();

        financial.registerRefund(
                refund(payment.id(), "150.00", key())
        );

        var details = financial.getReceivable(
                receivable.tenantId(),
                receivable.id()
        );

        assertThat(details.balance().netPaid())
                .isEqualTo(Money.ZERO);

        assertThat(details.receivable().status())
                .isEqualTo(ReceivableStatus.OPEN);
    }

    @Test
    void shouldRejectExcessiveRefund()
            throws Exception {

        var receivable = createReceivable();

        var payment = financial.registerPayment(
                payment(receivable, "50.00", key())
        ).value();

        financial.registerRefund(
                refund(payment.id(), "30.00", key())
        );

        assertThatThrownBy(() ->
                financial.registerRefund(
                        refund(payment.id(), "21.00", key())
                )
        ).isInstanceOf(FinancialDomainException.class);

        assertThat(
                refunds.sumByPaymentId(
                        receivable.tenantId(),
                        payment.id()
                )
        ).isEqualByComparingTo("30.00");
    }

    @Test
    void shouldReplayRefundWithoutDuplicatingMovement()
            throws Exception {

        var receivable = createReceivable();

        var payment = financial.registerPayment(
                payment(receivable, "50.00", key())
        ).value();

        var command = refund(
                payment.id(),
                "20.00",
                key()
        );

        var first = financial.registerRefund(command);

        var second = financial.registerRefund(command);

        assertThat(second.replayed()).isTrue();

        assertThat(second.value().id())
                .isEqualTo(first.value().id());

        assertThat(
                refunds.findByPaymentId(
                        receivable.tenantId(),
                        payment.id()
                )
        ).hasSize(1);
    }

    @Test
    void shouldRejectCrossTenantReceivableRead()
            throws Exception {

        var receivable = createReceivable();

        assertThatThrownBy(() ->
                financial.getReceivable(
                        tenantB.tenantId(),
                        receivable.id()
                )
        ).isInstanceOfSatisfying(
                FinancialApplicationException.class,
                exception -> assertThat(exception.getCode())
                        .isEqualTo(RECEIVABLE_NOT_FOUND)
        );
    }

    @Test
    void shouldRejectCrossTenantPayment()
            throws Exception {

        var receivable = createReceivable();

        var command = new FinancialUseCase.PaymentCommand(
                tenantB.tenantId(),
                receivable.id(),
                managerB,
                money("10.00"),
                PaymentMethod.PIX,
                null,
                null,
                key()
        );

        assertThatThrownBy(() ->
                financial.registerPayment(command)
        ).isInstanceOfSatisfying(
                FinancialApplicationException.class,
                exception -> assertThat(exception.getCode())
                        .isEqualTo(RECEIVABLE_NOT_FOUND)
        );
    }

    @Test
    void shouldRejectCrossTenantRefund()
            throws Exception {

        var receivable = createReceivable();

        var payment = financial.registerPayment(
                payment(receivable, "50.00", key())
        ).value();

        var command = new FinancialUseCase.RefundCommand(
                tenantB.tenantId(),
                payment.id(),
                managerB,
                money("10.00"),
                "Estorno indevido",
                null,
                key()
        );

        assertThatThrownBy(() ->
                financial.registerRefund(command)
        ).isInstanceOfSatisfying(
                FinancialApplicationException.class,
                exception -> assertThat(exception.getCode())
                        .isEqualTo(PAYMENT_NOT_FOUND)
        );
    }

    @Test
    void shouldRejectRefundBeforePayment()
            throws Exception {

        var receivable = createReceivable();

        var payment = financial.registerPayment(
                payment(receivable, "50.00", key())
        ).value();

        var command = new FinancialUseCase.RefundCommand(
                tenantA.tenantId(),
                payment.id(),
                managerA,
                money("10.00"),
                "Data inválida",
                payment.receivedAt().minusSeconds(1),
                key()
        );

        assertThatThrownBy(() ->
                financial.registerRefund(command)
        ).isInstanceOfSatisfying(
                FinancialApplicationException.class,
                exception -> assertThat(exception.getCode())
                        .isEqualTo(INVALID_OPERATION)
        );
    }
}
