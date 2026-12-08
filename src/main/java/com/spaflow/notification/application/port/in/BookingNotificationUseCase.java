package com.spaflow.notification.application.port.in;

import java.util.UUID;

public interface BookingNotificationUseCase {

    void bookingRequested(
            UUID tenantId,
            UUID bookingId
    );

    void bookingConfirmed(
            UUID tenantId,
            UUID bookingId
    );

    void bookingCancelled(
            UUID tenantId,
            UUID bookingId
    );

    void bookingRescheduled(
            UUID tenantId,
            UUID bookingId
    );
}
