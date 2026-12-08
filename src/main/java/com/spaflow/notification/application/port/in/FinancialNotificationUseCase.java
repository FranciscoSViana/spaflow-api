package com.spaflow.notification.application.port.in;

import java.util.UUID;

public interface FinancialNotificationUseCase {

    void paymentReceived(
            UUID tenantId,
            UUID paymentId
    );

    void paymentRefunded(
            UUID tenantId,
            UUID refundId
    );
}
