package com.spaflow.notification.application;

import com.spaflow.notification.application.port.in.NotificationEnqueueUseCase;
import com.spaflow.notification.application.port.in.NotificationEnqueueUseCase.EnqueueCommand;
import com.spaflow.notification.application.port.out.FinancialNotificationContextPort;
import com.spaflow.notification.application.port.out.FinancialNotificationContextPort.CustomerContext;
import com.spaflow.notification.application.port.out.FinancialNotificationContextPort.PaymentContext;
import com.spaflow.notification.application.port.out.FinancialNotificationContextPort.RefundContext;
import com.spaflow.notification.application.usecase.FinancialNotificationApplicationService;
import com.spaflow.notification.domain.exception.NotificationDomainException;
import com.spaflow.notification.domain.model.NotificationChannel;
import com.spaflow.notification.domain.model.NotificationEventType;
import com.spaflow.notification.domain.model.NotificationReference;
import com.spaflow.shared.application.port.out.DatabaseTimePort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class FinancialNotificationApplicationServiceTest {

    private static final UUID TENANT_ID =
            UUID.randomUUID();

    private static final UUID PAYMENT_ID =
            UUID.randomUUID();

    private static final UUID REFUND_ID =
            UUID.randomUUID();

    private static final Instant NOW =
            Instant.parse("2026-12-08T01:00:00Z");

    private static final ZoneId ZONE =
            ZoneId.of("America/Sao_Paulo");

    private FinancialNotificationContextPort contexts;

    private NotificationEnqueueUseCase enqueue;

    private DatabaseTimePort databaseTime;

    private FinancialNotificationApplicationService service;

    @BeforeEach
    void setUp() {

        contexts = mock(
                FinancialNotificationContextPort.class
        );

        enqueue = mock(
                NotificationEnqueueUseCase.class
        );

        databaseTime = mock(
                DatabaseTimePort.class
        );

        service =
                new FinancialNotificationApplicationService(
                        contexts,
                        enqueue,
                        databaseTime
                );

        when(databaseTime.now())
                .thenReturn(NOW);
    }

    @Test
    void shouldEnqueuePaymentForBothChannels() {

        registerPayment(
                customer(),
                "PIX",
                NOW,
                NOW
        );

        service.paymentReceived(
                TENANT_ID,
                PAYMENT_ID
        );

        List<EnqueueCommand> commands =
                captureCommands(2);

        assertThat(commands)
                .extracting(EnqueueCommand::channel)
                .containsExactly(
                        NotificationChannel.EMAIL,
                        NotificationChannel.SMS
                );

        assertThat(commands)
                .allSatisfy(command -> {

                    assertThat(command.tenantId())
                            .isEqualTo(TENANT_ID);

                    assertThat(command.eventType())
                            .isEqualTo(
                                    NotificationEventType.PAYMENT_RECEIVED
                            );

                    assertThat(command.reference())
                            .isEqualTo(
                                    NotificationReference.payment(
                                            PAYMENT_ID
                                    )
                            );

                    assertThat(command.scheduledAt())
                            .isEqualTo(NOW);

                    assertThat(command.expiresAt())
                            .isEqualTo(
                                    NOW.plus(Duration.ofHours(24))
                            );
                });
    }

    @Test
    void shouldEnqueueRefundForBothChannels() {

        registerRefund(
                customer(),
                NOW,
                NOW
        );

        service.paymentRefunded(
                TENANT_ID,
                REFUND_ID
        );

        assertThat(captureCommands(2))
                .allSatisfy(command -> {

                    assertThat(command.eventType())
                            .isEqualTo(
                                    NotificationEventType.PAYMENT_REFUNDED
                            );

                    assertThat(command.reference())
                            .isEqualTo(
                                    NotificationReference.refund(
                                            REFUND_ID
                                    )
                            );

                    assertThat(command.variables())
                            .containsEntry(
                                    "refundReference",
                                    REFUND_ID.toString()
                            );
                });
    }

    @Test
    void shouldFormatPartialPaymentAmount() {

        registerPayment(
                customer(),
                "PIX",
                NOW,
                NOW
        );

        service.paymentReceived(
                TENANT_ID,
                PAYMENT_ID
        );

        assertThat(captureCommands(2))
                .allSatisfy(command -> {

                    String amount =
                            command.variables()
                                    .get("paymentAmount");

                    assertThat(normalizeSpaces(amount))
                            .isEqualTo("R$ 75,50");
                });
    }

    @Test
    void shouldFormatPartialRefundAmount() {

        registerRefund(
                customer(),
                NOW,
                NOW
        );

        service.paymentRefunded(
                TENANT_ID,
                REFUND_ID
        );

        assertThat(captureCommands(2))
                .allSatisfy(command -> {

                    String amount =
                            command.variables()
                                    .get("refundAmount");

                    assertThat(normalizeSpaces(amount))
                            .isEqualTo("R$ 25,25");
                });
    }

    @ParameterizedTest
    @CsvSource({
            "PIX,Pix",
            "CASH,Dinheiro",
            "CREDIT_CARD,Cartão de crédito",
            "DEBIT_CARD,Cartão de débito",
            "BANK_TRANSFER,Transferência bancária",
            "OTHER,Outros"
    })
    void shouldFormatPaymentMethod(
            String method,
            String expected
    ) {

        registerPayment(
                customer(),
                method,
                NOW,
                NOW
        );

        service.paymentReceived(
                TENANT_ID,
                PAYMENT_ID
        );

        assertThat(captureCommands(2))
                .allSatisfy(command ->
                        assertThat(command.variables())
                                .containsEntry(
                                        "paymentMethod",
                                        expected
                                )
                );
    }

    @Test
    void shouldFormatPaymentDateUsingTenantTimezone() {

        registerPayment(
                customer(),
                "PIX",
                NOW,
                NOW
        );

        service.paymentReceived(
                TENANT_ID,
                PAYMENT_ID
        );

        assertThat(captureCommands(2))
                .allSatisfy(command ->
                        assertThat(command.variables())
                                .containsEntry(
                                        "paymentDate",
                                        "07/12/2026"
                                )
                );
    }

    @Test
    void shouldFormatRefundDateUsingTenantTimezone() {

        registerRefund(
                customer(),
                NOW,
                NOW
        );

        service.paymentRefunded(
                TENANT_ID,
                REFUND_ID
        );

        assertThat(captureCommands(2))
                .allSatisfy(command ->
                        assertThat(command.variables())
                                .containsEntry(
                                        "refundDate",
                                        "07/12/2026"
                                )
                );
    }

    @Test
    void shouldUsePersistedCustomerDestinations() {

        registerPayment(
                customer(),
                "PIX",
                NOW,
                NOW
        );

        service.paymentReceived(
                TENANT_ID,
                PAYMENT_ID
        );

        assertThat(captureCommands(2))
                .extracting(EnqueueCommand::destination)
                .containsExactly(
                        "cliente@example.com",
                        "+5511999999999"
                );
    }

    @Test
    void shouldPreserveMissingDestinationsForEnqueueValidation() {

        CustomerContext customer =
                new CustomerContext(
                        TENANT_ID,
                        "Spa da Lu",
                        "Cliente Teste",
                        null,
                        " ",
                        "Massagem Relaxante",
                        ZONE
                );

        registerPayment(
                customer,
                "PIX",
                NOW,
                NOW
        );

        service.paymentReceived(
                TENANT_ID,
                PAYMENT_ID
        );

        assertThat(captureCommands(2))
                .allSatisfy(command ->
                        assertThat(command.destination())
                                .isNull()
                );
    }

    @Test
    void shouldRejectMissingPaymentContext() {

        when(contexts.findPayment(
                TENANT_ID,
                PAYMENT_ID
        )).thenReturn(Optional.empty());

        assertThatThrownBy(() ->
                service.paymentReceived(
                        TENANT_ID,
                        PAYMENT_ID
                )
        ).isInstanceOf(
                NotificationDomainException.class
        );

        verifyNoInteractions(enqueue);
    }

    @Test
    void shouldRejectMissingRefundContext() {

        when(contexts.findRefund(
                TENANT_ID,
                REFUND_ID
        )).thenReturn(Optional.empty());

        assertThatThrownBy(() ->
                service.paymentRefunded(
                        TENANT_ID,
                        REFUND_ID
                )
        ).isInstanceOf(
                NotificationDomainException.class
        );

        verifyNoInteractions(enqueue);
    }

    @Test
    void shouldRejectPaymentFromAnotherTenant() {

        CustomerContext foreignCustomer =
                new CustomerContext(
                        UUID.randomUUID(),
                        "Outro Spa",
                        "Outro Cliente",
                        "other@example.com",
                        null,
                        "Outro Serviço",
                        ZONE
                );

        registerPayment(
                foreignCustomer,
                "PIX",
                NOW,
                NOW
        );

        assertThatThrownBy(() ->
                service.paymentReceived(
                        TENANT_ID,
                        PAYMENT_ID
                )
        ).isInstanceOf(
                NotificationDomainException.class
        );

        verifyNoInteractions(enqueue);
    }

    @Test
    void shouldRejectRefundFromAnotherTenant() {

        CustomerContext foreignCustomer =
                new CustomerContext(
                        UUID.randomUUID(),
                        "Outro Spa",
                        "Outro Cliente",
                        "other@example.com",
                        null,
                        "Outro Serviço",
                        ZONE
                );

        registerRefund(
                foreignCustomer,
                NOW,
                NOW
        );

        assertThatThrownBy(() ->
                service.paymentRefunded(
                        TENANT_ID,
                        REFUND_ID
                )
        ).isInstanceOf(
                NotificationDomainException.class
        );

        verifyNoInteractions(enqueue);
    }

    @Test
    void shouldRejectMismatchedPaymentReference() {

        when(contexts.findPayment(
                TENANT_ID,
                PAYMENT_ID
        )).thenReturn(
                Optional.of(
                        new PaymentContext(
                                UUID.randomUUID(),
                                customer(),
                                new BigDecimal("75.50"),
                                "PIX",
                                NOW,
                                NOW
                        )
                )
        );

        assertThatThrownBy(() ->
                service.paymentReceived(
                        TENANT_ID,
                        PAYMENT_ID
                )
        ).isInstanceOf(
                NotificationDomainException.class
        );

        verifyNoInteractions(enqueue);
    }

    @Test
    void shouldSkipExpiredPaymentNotification() {

        Instant createdAt =
                NOW.minus(Duration.ofHours(25));

        registerPayment(
                customer(),
                "PIX",
                createdAt,
                createdAt
        );

        service.paymentReceived(
                TENANT_ID,
                PAYMENT_ID
        );

        verifyNoInteractions(enqueue);
    }

    @Test
    void shouldSkipExpiredRefundNotification() {

        Instant createdAt =
                NOW.minus(Duration.ofHours(24));

        registerRefund(
                customer(),
                createdAt,
                createdAt
        );

        service.paymentRefunded(
                TENANT_ID,
                REFUND_ID
        );

        verifyNoInteractions(enqueue);
    }

    @Test
    void shouldNotifyRecentlyRegisteredHistoricalPayment() {

        Instant receivedAt =
                NOW.minus(Duration.ofDays(7));

        registerPayment(
                customer(),
                "PIX",
                receivedAt,
                NOW
        );

        service.paymentReceived(
                TENANT_ID,
                PAYMENT_ID
        );

        assertThat(captureCommands(2))
                .allSatisfy(command -> {

                    assertThat(command.scheduledAt())
                            .isEqualTo(NOW);

                    assertThat(command.expiresAt())
                            .isEqualTo(
                                    NOW.plus(Duration.ofHours(24))
                            );
                });
    }

    @Test
    void shouldRejectUnsupportedPaymentMethod() {

        registerPayment(
                customer(),
                "UNKNOWN",
                NOW,
                NOW
        );

        assertThatThrownBy(() ->
                service.paymentReceived(
                        TENANT_ID,
                        PAYMENT_ID
                )
        ).isInstanceOf(
                NotificationDomainException.class
        );

        verifyNoInteractions(enqueue);
    }

    @Test
    void shouldPropagatePaymentEnqueueFailure() {

        registerPayment(
                customer(),
                "PIX",
                NOW,
                NOW
        );

        when(enqueue.enqueue(
                any(EnqueueCommand.class)
        )).thenThrow(
                new NotificationDomainException(
                        "Outbox failure"
                )
        );

        assertThatThrownBy(() ->
                service.paymentReceived(
                        TENANT_ID,
                        PAYMENT_ID
                )
        ).isInstanceOf(
                NotificationDomainException.class
        );
    }

    @Test
    void shouldPropagateRefundEnqueueFailure() {

        registerRefund(
                customer(),
                NOW,
                NOW
        );

        when(enqueue.enqueue(
                any(EnqueueCommand.class)
        )).thenThrow(
                new NotificationDomainException(
                        "Outbox failure"
                )
        );

        assertThatThrownBy(() ->
                service.paymentRefunded(
                        TENANT_ID,
                        REFUND_ID
                )
        ).isInstanceOf(
                NotificationDomainException.class
        );
    }

    private CustomerContext customer() {

        return new CustomerContext(
                TENANT_ID,
                "Spa da Lu",
                "Cliente Teste",
                "cliente@example.com",
                "+5511999999999",
                "Massagem Relaxante",
                ZONE
        );
    }

    private void registerPayment(
            CustomerContext customer,
            String method,
            Instant receivedAt,
            Instant createdAt
    ) {

        when(contexts.findPayment(
                TENANT_ID,
                PAYMENT_ID
        )).thenReturn(
                Optional.of(
                        new PaymentContext(
                                PAYMENT_ID,
                                customer,
                                new BigDecimal("75.50"),
                                method,
                                receivedAt,
                                createdAt
                        )
                )
        );
    }

    private void registerRefund(
            CustomerContext customer,
            Instant refundedAt,
            Instant createdAt
    ) {

        when(contexts.findRefund(
                TENANT_ID,
                REFUND_ID
        )).thenReturn(
                Optional.of(
                        new RefundContext(
                                REFUND_ID,
                                customer,
                                new BigDecimal("25.25"),
                                refundedAt,
                                createdAt
                        )
                )
        );
    }

    private List<EnqueueCommand> captureCommands(
            int expected
    ) {

        ArgumentCaptor<EnqueueCommand> captor =
                ArgumentCaptor.forClass(
                        EnqueueCommand.class
                );

        verify(enqueue, times(expected))
                .enqueue(captor.capture());

        return captor.getAllValues();
    }

    private String normalizeSpaces(
            String value
    ) {

        return value
                .replace('\u00A0', ' ')
                .replace('\u202F', ' ');
    }
}
