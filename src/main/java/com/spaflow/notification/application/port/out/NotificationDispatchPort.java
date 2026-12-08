package com.spaflow.notification.application.port.out;

import com.spaflow.notification.domain.model
        .NotificationAttempt;
import com.spaflow.notification.domain.model
        .NotificationOutbox;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface NotificationDispatchPort {

    List<NotificationOutbox> claim(
            int batchSize,
            Duration leaseDuration
    );

    boolean completeAttempt(
            NotificationOutbox claimedNotification,
            NotificationOutbox completedNotification,
            NotificationAttempt attempt
    );

    List<NotificationOutbox> findExpiredClaims(
            int batchSize
    );

    boolean recoverExpiredClaim(
            NotificationOutbox expiredClaim,
            NotificationOutbox recoveredNotification,
            NotificationAttempt attempt
    );

    int cancelExpiredNotifications(
            int batchSize
    );

    boolean cancelPending(
            UUID tenantId,
            UUID notificationId,
            String reason,
            Instant now
    );
}
