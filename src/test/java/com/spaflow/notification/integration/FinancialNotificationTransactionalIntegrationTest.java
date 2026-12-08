package com.spaflow.notification.integration;

import com.spaflow.booking.application.usecase.ConfirmBookingUseCase;
import com.spaflow.financial.application.port.in.FinancialUseCase;
import com.spaflow.financial.domain.model.Money;
import com.spaflow.financial.domain.model.PaymentMethod;
import com.spaflow.notification.application.port.out.NotificationPayloadCryptoPort;
import com.spaflow.notification.domain.model.NotificationEventType;
import com.spaflow.notification.domain.model.NotificationOutbox;
import com.spaflow.notification.domain.model.NotificationStatus;
import com.spaflow.notification.support.NotificationSecurityIntegrationTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class FinancialNotificationTransactionalIntegrationTest
        extends NotificationSecurityIntegrationTestSupport {

    private static final NotificationEventType PAYMENT_RECEIVED =
            NotificationEventType.PAYMENT_RECEIVED;

    private static final NotificationEventType PAYMENT_REFUNDED =
            NotificationEventType.PAYMENT_REFUNDED;

    @Autowired
    private ConfirmBookingUseCase confirmBooking;

    @Autowired
    private FinancialUseCase financial;

    @Autowired
    private NotificationPayloadCryptoPort crypto;

    @Test
    void shouldAutomaticallyEnqueuePaymentNotification()
            throws Exception {

        configureNotifications(
                tenantA.tenantId(),
                PAYMENT_RECEIVED,
                EMAIL
        );

        FinancialFixture fixture = createFinancialFixture();

        var payment = financial.registerPayment(
                paymentCommand(fixture)
        );

        assertThat(payment.replayed()).isFalse();

        var notification = findNotification(
                PAYMENT_RECEIVED,
                "PAYMENT",
                payment.value().id()
        );

        assertThat(notification.status())
                .isEqualTo(NotificationStatus.PENDING);

        assertThat(notification.tenantId())
                .isEqualTo(tenantA.tenantId());

        assertThat(notification.reference().id())
                .isEqualTo(payment.value().id());

        assertThat(notification.reference().revision())
                .isNull();

        assertThat(notification.attempts())
                .isZero();

        var message = crypto.decrypt(
                tenantA.tenantId(),
                notification.id(),
                notification.payload()
        );

        assertThat(message.body())
                .contains("Cliente Teste")
                .doesNotContain("{{customerName}}");

        assertThat(message.destination())
                .isEqualTo(fixture.email());

        assertThat(countFinancialNotifications(
                PAYMENT_RECEIVED
        )).isEqualTo(1);
    }

    @Test
    void shouldNotDuplicateNotificationWhenPaymentIsReplayed()
            throws Exception {

        configureNotifications(
                tenantA.tenantId(),
                PAYMENT_RECEIVED,
                EMAIL
        );

        FinancialFixture fixture = createFinancialFixture();

        var command = paymentCommand(fixture);

        var first = financial.registerPayment(command);

        var original = findNotification(
                PAYMENT_RECEIVED,
                "PAYMENT",
                first.value().id()
        );

        var replay = financial.registerPayment(command);

        assertThat(first.replayed()).isFalse();

        assertThat(replay.replayed()).isTrue();

        assertThat(replay.value().id())
                .isEqualTo(first.value().id());

        var persisted = findNotification(
                PAYMENT_RECEIVED,
                "PAYMENT",
                replay.value().id()
        );

        assertThat(persisted.id())
                .isEqualTo(original.id());

        assertThat(persisted.idempotencyKey())
                .isEqualTo(original.idempotencyKey());

        assertThat(countFinancialNotifications(
                PAYMENT_RECEIVED
        )).isEqualTo(1);
    }

    @Test
    void shouldAutomaticallyEnqueueRefundNotification()
            throws Exception {

        configureFinancialNotifications();

        FinancialFixture fixture = createFinancialFixture();

        var payment = financial.registerPayment(
                paymentCommand(fixture)
        );

        var refund = financial.registerRefund(
                refundCommand(payment.value().id())
        );

        assertThat(refund.replayed()).isFalse();

        var notification = findNotification(
                PAYMENT_REFUNDED,
                "REFUND",
                refund.value().id()
        );

        assertThat(notification.status())
                .isEqualTo(NotificationStatus.PENDING);

        assertThat(notification.reference().id())
                .isEqualTo(refund.value().id());

        assertThat(notification.reference().revision())
                .isNull();

        var message = crypto.decrypt(
                tenantA.tenantId(),
                notification.id(),
                notification.payload()
        );

        assertThat(message.destination())
                .isEqualTo(fixture.email());

        assertThat(message.body())
                .contains("Cliente Teste");

        assertThat(countFinancialNotifications(
                PAYMENT_RECEIVED
        )).isEqualTo(1);

        assertThat(countFinancialNotifications(
                PAYMENT_REFUNDED
        )).isEqualTo(1);
    }

    @Test
    void shouldNotDuplicateNotificationWhenRefundIsReplayed()
            throws Exception {

        configureFinancialNotifications();

        FinancialFixture fixture = createFinancialFixture();

        var payment = financial.registerPayment(
                paymentCommand(fixture)
        );

        var command = refundCommand(
                payment.value().id()
        );

        var first = financial.registerRefund(command);

        var original = findNotification(
                PAYMENT_REFUNDED,
                "REFUND",
                first.value().id()
        );

        var replay = financial.registerRefund(command);

        assertThat(first.replayed()).isFalse();

        assertThat(replay.replayed()).isTrue();

        assertThat(replay.value().id())
                .isEqualTo(first.value().id());

        var persisted = findNotification(
                PAYMENT_REFUNDED,
                "REFUND",
                replay.value().id()
        );

        assertThat(persisted.id())
                .isEqualTo(original.id());

        assertThat(persisted.idempotencyKey())
                .isEqualTo(original.idempotencyKey());

        assertThat(countFinancialNotifications(
                PAYMENT_REFUNDED
        )).isEqualTo(1);
    }

    @Test
    void shouldRegisterPaymentWithoutNotificationWhenDisabled()
            throws Exception {

        configurePreference(
                tenantA.tenantId(),
                PAYMENT_RECEIVED,
                EMAIL,
                false
        );

        configureTemplate(
                tenantA.tenantId(),
                PAYMENT_RECEIVED,
                EMAIL
        );

        FinancialFixture fixture = createFinancialFixture();

        var payment = financial.registerPayment(
                paymentCommand(fixture)
        );

        assertThat(payment.replayed()).isFalse();

        assertThat(payment.value().id())
                .isNotNull();

        assertThat(countFinancialNotifications(
                PAYMENT_RECEIVED
        )).isZero();
    }

    @Test
    void shouldRollbackPaymentAndNotificationTogether()
            throws Exception {

        configureFinancialNotifications();

        FinancialFixture fixture = createFinancialFixture();

        var command = paymentCommand(fixture);

        var before = financial.getReceivable(
                tenantA.tenantId(),
                fixture.receivableId()
        );

        transactions.executeWithoutResult(status -> {

            var payment = financial.registerPayment(command);

            assertThat(payment.replayed()).isFalse();

            assertThat(countFinancialNotifications(
                    PAYMENT_RECEIVED
            )).isEqualTo(1);

            assertThat(findNotification(
                    PAYMENT_RECEIVED,
                    "PAYMENT",
                    payment.value().id()
            ).status()).isEqualTo(
                    NotificationStatus.PENDING
            );

            status.setRollbackOnly();
        });

        var after = financial.getReceivable(
                tenantA.tenantId(),
                fixture.receivableId()
        );

        assertThat(after.balance())
                .usingRecursiveComparison()
                .isEqualTo(before.balance());

        assertThat(after.receivable())
                .usingRecursiveComparison()
                .isEqualTo(before.receivable());

        assertThat(countFinancialNotifications(
                PAYMENT_RECEIVED
        )).isZero();

        var retry = financial.registerPayment(command);

        assertThat(retry.replayed()).isFalse();

        assertThat(countFinancialNotifications(
                PAYMENT_RECEIVED
        )).isEqualTo(1);
    }

    @Test
    void shouldRollbackRefundAndNotificationTogether()
            throws Exception {

        configureFinancialNotifications();

        FinancialFixture fixture = createFinancialFixture();

        var payment = financial.registerPayment(
                paymentCommand(fixture)
        );

        var command = refundCommand(
                payment.value().id()
        );

        var before = financial.getReceivable(
                tenantA.tenantId(),
                fixture.receivableId()
        );

        transactions.executeWithoutResult(status -> {

            var refund = financial.registerRefund(command);

            assertThat(refund.replayed()).isFalse();

            assertThat(countFinancialNotifications(
                    PAYMENT_REFUNDED
            )).isEqualTo(1);

            assertThat(findNotification(
                    PAYMENT_REFUNDED,
                    "REFUND",
                    refund.value().id()
            ).status()).isEqualTo(
                    NotificationStatus.PENDING
            );

            status.setRollbackOnly();
        });

        var after = financial.getReceivable(
                tenantA.tenantId(),
                fixture.receivableId()
        );

        assertThat(after.balance())
                .usingRecursiveComparison()
                .isEqualTo(before.balance());

        assertThat(after.receivable())
                .usingRecursiveComparison()
                .isEqualTo(before.receivable());

        assertThat(countFinancialNotifications(
                PAYMENT_RECEIVED
        )).isEqualTo(1);

        assertThat(countFinancialNotifications(
                PAYMENT_REFUNDED
        )).isZero();

        var retry = financial.registerRefund(command);

        assertThat(retry.replayed()).isFalse();

        assertThat(countFinancialNotifications(
                PAYMENT_REFUNDED
        )).isEqualTo(1);
    }

    @Test
    void shouldIsolateFinancialNotificationsBetweenTenants()
            throws Exception {

        configureFinancialNotifications();

        FinancialFixture fixture = createFinancialFixture();

        var payment = financial.registerPayment(
                paymentCommand(fixture)
        );

        var notification = findNotification(
                PAYMENT_RECEIVED,
                "PAYMENT",
                payment.value().id()
        );

        assertThat(outbox.findById(
                tenantA.tenantId(),
                notification.id()
        )).isPresent();

        assertThat(outbox.findById(
                tenantB.tenantId(),
                notification.id()
        )).isEmpty();

        Long count = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM notification_outbox
                        WHERE tenant_id = ?
                          AND reference_type = 'PAYMENT'
                          AND reference_id = ?
                        """,
                Long.class,
                tenantB.tenantId(),
                payment.value().id()
        );

        assertThat(count).isZero();
    }

    private FinancialFixture createFinancialFixture()
            throws Exception {

        var booking = createPublicBooking(tenantA);

        confirmBooking.execute(
                tenantA.tenantId(),
                booking.bookingId(),
                managerA
        );

        var receivable = financial.createReceivable(
                tenantA.tenantId(),
                booking.bookingId()
        );

        return new FinancialFixture(
                receivable.value().id(),
                booking.verificationId() + "@example.test"
        );
    }

    private FinancialUseCase.PaymentCommand paymentCommand(
            FinancialFixture fixture
    ) {

        return new FinancialUseCase.PaymentCommand(
                tenantA.tenantId(),
                fixture.receivableId(),
                managerA,
                Money.of(new BigDecimal("100.00")),
                PaymentMethod.PIX,
                "Pagamento de integração",
                null,
                UUID.randomUUID().toString()
        );
    }

    private FinancialUseCase.RefundCommand refundCommand(
            UUID paymentId
    ) {

        return new FinancialUseCase.RefundCommand(
                tenantA.tenantId(),
                paymentId,
                managerA,
                Money.of(new BigDecimal("25.00")),
                "Estorno de integração",
                null,
                UUID.randomUUID().toString()
        );
    }

    private void configureFinancialNotifications() {

        configureNotifications(
                tenantA.tenantId(),
                PAYMENT_RECEIVED,
                EMAIL
        );

        configureNotifications(
                tenantA.tenantId(),
                PAYMENT_REFUNDED,
                EMAIL
        );
    }

    private NotificationOutbox findNotification(
            NotificationEventType event,
            String referenceType,
            UUID referenceId
    ) {

        UUID id = jdbc.queryForObject(
                """
                        SELECT id
                        FROM notification_outbox
                        WHERE tenant_id = ?
                          AND event_type = ?
                          AND reference_type = ?
                          AND reference_id = ?
                          AND channel = 'EMAIL'
                        """,
                UUID.class,
                tenantA.tenantId(),
                event.name(),
                referenceType,
                referenceId
        );

        return outbox.findById(
                tenantA.tenantId(),
                id
        ).orElseThrow();
    }

    private long countFinancialNotifications(
            NotificationEventType event
    ) {

        Long count = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM notification_outbox
                        WHERE tenant_id = ?
                          AND event_type = ?
                        """,
                Long.class,
                tenantA.tenantId(),
                event.name()
        );

        return count == null ? 0L : count;
    }

    private record FinancialFixture(
            UUID receivableId,
            String email
    ) {
    }
}
