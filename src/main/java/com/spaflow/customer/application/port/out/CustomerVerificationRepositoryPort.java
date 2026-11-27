package com.spaflow.customer.application.port.out;

import com.spaflow.customer.domain.model.VerificationChannel;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface CustomerVerificationRepositoryPort {

    record Verification(
            UUID id,
            UUID tenantId,
            String fullName,
            String email,
            String phone,
            VerificationChannel channel,
            String codeHash,
            Instant verifiedAt,
            int attempts,
            int resendCount,
            Instant expiresAt,
            Instant lastSentAt,
            String tokenHash,
            Instant tokenExpiresAt,
            Instant consumedAt
    ) {
    }

    void create(
            UUID id,
            UUID tenantId,
            String fullName,
            String email,
            String phone,
            VerificationChannel channel,
            String codeHash,
            Instant expiresAt
    );

    Optional<Verification> find(
            UUID tenantId,
            UUID verificationId
    );

    Optional<Verification> findForUpdate(
            UUID tenantId,
            UUID verificationId
    );

    boolean registerFailedAttempt(
            UUID tenantId,
            UUID verificationId,
            int maxAttempts
    );

    boolean markVerified(
            UUID tenantId,
            UUID verificationId,
            VerificationChannel channel,
            Instant verifiedAt,
            String tokenHash,
            Instant tokenExpiresAt
    );

    boolean consumeToken(
            UUID tenantId,
            String tokenHash,
            Instant now
    );

    boolean replaceCode(
            UUID tenantId,
            UUID verificationId,
            VerificationChannel channel,
            String newCodeHash,
            Instant newExpiresAt,
            Instant now,
            int maxResends,
            Instant resendAllowedBefore
    );

    Optional<Verification> findByTokenHash(
            UUID tenantId,
            String tokenHash
    );

    Optional<Verification> findByTokenHashForUpdate(
            UUID tenantId,
            String tokenHash
    );
}
