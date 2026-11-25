package com.spaflow.customer.domain.model;

import java.time.Instant;
import java.util.UUID;

public record OtpNotification(
        UUID id,
        UUID tenantId,
        UUID verificationId,
        VerificationChannel channel,
        String encryptedPayload,
        String encryptionKeyVersion,
        int attempts,
        int maxAttempts,
        Instant expiresAt,
        UUID claimToken,
        Instant lockedUntil
) {

    public boolean isExpired(Instant now) {
        return !expiresAt.isAfter(now);
    }

    public boolean hasRemainingAttempts() {
        return attempts < maxAttempts;
    }

    @Override
    public String toString() {
        return "OtpNotification[id=" + id
                + ", channel=" + channel
                + ", attempts=" + attempts
                + ", maxAttempts=" + maxAttempts
                + "]";
    }
}
