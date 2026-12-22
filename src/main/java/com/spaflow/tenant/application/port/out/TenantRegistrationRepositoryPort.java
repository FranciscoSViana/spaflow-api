package com.spaflow.tenant.application.port.out;

import com.spaflow.tenant.domain.model.TenantRegistration;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface TenantRegistrationRepositoryPort {

    boolean insert(
            TenantRegistration registration
    );

    Optional<TenantRegistration> findByIdempotencyKey(
            UUID idempotencyKey
    );

    Optional<TenantRegistration> findByIdForUpdate(
            UUID registrationId
    );

    Optional<UUID> findRegistrationIdByTokenHash(
            String tokenHash
    );

    Instant databaseNow();

    void insertVerification(
            UUID verificationId,
            UUID registrationId,
            String tokenHash,
            Instant createdAt,
            Instant expiresAt
    );

    void revokeOutstandingVerifications(
            UUID registrationId
    );

    Optional<Instant> consumeVerification(
            UUID registrationId,
            String tokenHash
    );

    boolean markEmailVerified(
            UUID registrationId,
            Instant verifiedAt
    );
}
