package com.spaflow.customer.application.port.out;

import com.spaflow.customer.domain.model.VerificationChannel;

import java.time.Instant;
import java.util.UUID;

public interface OtpNotificationOutboxRepositoryPort {

    void enqueue(
            UUID id,
            UUID tenantId,
            UUID verificationId,
            VerificationChannel channel,
            String encryptedPayload,
            String keyVersion,
            Instant expiresAt
    );

    void cancelPending(
            UUID tenantId,
            UUID verificationId
    );
}
