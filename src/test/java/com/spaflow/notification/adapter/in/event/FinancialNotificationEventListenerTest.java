package com.spaflow.notification.adapter.in.event;

import com.spaflow.financial.domain.event.FinancialPaymentReceivedEvent;
import com.spaflow.financial.domain.event.FinancialPaymentRefundedEvent;
import com.spaflow.notification.application.port.in.FinancialNotificationUseCase;
import com.spaflow.notification.domain.exception.NotificationDomainException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class FinancialNotificationEventListenerTest {

    private static final UUID TENANT_ID =
            UUID.randomUUID();

    private static final UUID PAYMENT_ID =
            UUID.randomUUID();

    private static final UUID REFUND_ID =
            UUID.randomUUID();

    private FinancialNotificationUseCase notifications;

    private FinancialNotificationEventListener listener;

    @BeforeEach
    void setUp() {

        notifications = mock(
                FinancialNotificationUseCase.class
        );

        listener =
                new FinancialNotificationEventListener(
                        notifications
                );
    }

    @Test
    void shouldForwardPaymentReceivedEvent() {

        listener.onPaymentReceived(
                new FinancialPaymentReceivedEvent(
                        TENANT_ID,
                        PAYMENT_ID
                )
        );

        verify(notifications).paymentReceived(
                TENANT_ID,
                PAYMENT_ID
        );

        verifyNoMoreInteractions(notifications);
    }

    @Test
    void shouldForwardPaymentRefundedEvent() {

        listener.onPaymentRefunded(
                new FinancialPaymentRefundedEvent(
                        TENANT_ID,
                        REFUND_ID
                )
        );

        verify(notifications).paymentRefunded(
                TENANT_ID,
                REFUND_ID
        );

        verifyNoMoreInteractions(notifications);
    }

    @Test
    void shouldPropagatePaymentNotificationFailure() {

        doThrow(
                new NotificationDomainException(
                        "Payment notification failed"
                )
        ).when(notifications).paymentReceived(
                TENANT_ID,
                PAYMENT_ID
        );

        assertThatThrownBy(() ->
                listener.onPaymentReceived(
                        new FinancialPaymentReceivedEvent(
                                TENANT_ID,
                                PAYMENT_ID
                        )
                )
        ).isInstanceOf(
                NotificationDomainException.class
        );
    }

    @Test
    void shouldPropagateRefundNotificationFailure() {

        doThrow(
                new NotificationDomainException(
                        "Refund notification failed"
                )
        ).when(notifications).paymentRefunded(
                TENANT_ID,
                REFUND_ID
        );

        assertThatThrownBy(() ->
                listener.onPaymentRefunded(
                        new FinancialPaymentRefundedEvent(
                                TENANT_ID,
                                REFUND_ID
                        )
                )
        ).isInstanceOf(
                NotificationDomainException.class
        );
    }

    @Test
    void shouldRejectPaymentEventWithoutTenant() {

        assertThatThrownBy(() ->
                new FinancialPaymentReceivedEvent(
                        null,
                        PAYMENT_ID
                )
        ).isInstanceOf(
                NullPointerException.class
        );

        verifyNoInteractions(notifications);
    }

    @Test
    void shouldRejectRefundEventWithoutReference() {

        assertThatThrownBy(() ->
                new FinancialPaymentRefundedEvent(
                        TENANT_ID,
                        null
                )
        ).isInstanceOf(
                NullPointerException.class
        );

        verifyNoInteractions(notifications);
    }
}
