package com.spaflow.notification.adapter.in.event;

import com.spaflow.financial.domain.event.FinancialPaymentReceivedEvent;
import com.spaflow.financial.domain.event.FinancialPaymentRefundedEvent;
import com.spaflow.notification.application.port.in.FinancialNotificationUseCase;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;

@Component
public class FinancialNotificationEventListener {

    private final FinancialNotificationUseCase notifications;

    public FinancialNotificationEventListener(
            FinancialNotificationUseCase notifications
    ) {

        this.notifications =
                Objects.requireNonNull(notifications);
    }

    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void onPaymentReceived(
            FinancialPaymentReceivedEvent event
    ) {

        Objects.requireNonNull(event);

        notifications.paymentReceived(
                event.tenantId(),
                event.paymentId()
        );
    }

    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void onPaymentRefunded(
            FinancialPaymentRefundedEvent event
    ) {

        Objects.requireNonNull(event);

        notifications.paymentRefunded(
                event.tenantId(),
                event.refundId()
        );
    }
}
