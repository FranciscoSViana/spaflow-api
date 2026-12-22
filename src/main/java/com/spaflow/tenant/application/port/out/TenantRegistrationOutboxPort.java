package com.spaflow.tenant.application.port.out;

import com.spaflow.notification.domain.model.EncryptedNotificationPayload;

import java.util.Optional;
import java.util.UUID;

public interface TenantRegistrationOutboxPort {

    void enqueue(
            UUID messageId,
            UUID verificationId,
            EncryptedNotificationPayload payload
    );

    void cleanupUnavailable();

    Optional<ClaimedMessage> claim();

    boolean isDeliverable(
            UUID messageId,
            UUID leaseId
    );

    boolean markSent(
            UUID messageId,
            UUID leaseId
    );

    void markFailure(
            UUID messageId,
            UUID leaseId,
            int delaySeconds
    );

    void cancel(
            UUID messageId,
            UUID leaseId
    );

    record ClaimedMessage(

            UUID id,

            UUID registrationId,

            UUID leaseId,

            int attempts,

            EncryptedNotificationPayload payload

    ) {
    }
}
