package com.spaflow.customer.application.port.out;

import com.spaflow.customer.domain.model.OtpNotification;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface OtpNotificationDispatchPort {

    List<OtpNotification> claim(
            int batchSize,
            Duration leaseDuration
    );

    boolean markSent(
            UUID id,
            UUID claimToken
    );

    boolean scheduleRetry(
            UUID id,
            UUID claimToken,
            Instant nextAttemptAt,
            String errorCode
    );

    boolean markFailed(
            UUID id,
            UUID claimToken,
            String errorCode
    );

    boolean markCancelled(
            UUID id,
            UUID claimToken,
            String reason
    );

    int recoverExpiredClaims();

    int cancelExpiredNotifications();
}
