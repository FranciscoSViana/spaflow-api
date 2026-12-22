package com.spaflow.tenant.application.port.out;

import com.spaflow.notification.domain.model.EncryptedNotificationPayload;
import com.spaflow.tenant.application.port.in.TenantRegistrationManagementUseCase;
import com.spaflow.tenant.domain.model.TenantRegistrationStatus;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TenantRegistrationManagementRepositoryPort {

    List<TenantRegistrationManagementUseCase.Registration> list(
            TenantRegistrationStatus status,
            long offset,
            int size
    );

    long count(TenantRegistrationStatus status);

    Optional<TenantRegistrationManagementUseCase.Registration> find(
            UUID registrationId,
            boolean forUpdate
    );

    void approve(UUID registrationId, UUID reviewerId, UUID tenantId);

    void reject(UUID registrationId, UUID reviewerId, String reason);

    boolean issueInvitation(
            UUID registrationId,
            String tokenHash,
            UUID messageId,
            EncryptedNotificationPayload payload
    );

    boolean lockValidInvitation(UUID registrationId, String tokenHash);

    boolean lockActiveTenant(UUID tenantId);

    Optional<ExistingUser> lockUser(String email);

    UUID createUser(String email, String fullName, String passwordHash);

    void grantOwner(UUID tenantId, UUID userId);

    void activateInvitation(UUID registrationId, UUID userId);

    void cleanupDeliveries();

    Optional<Delivery> claimDelivery(UUID leaseId);

    void finishDelivery(
            UUID registrationId,
            UUID leaseId,
            boolean successful
    );

    record ExistingUser(
            UUID id,
            String passwordHash,
            String status,
            Instant emailVerifiedAt
    ) {

        @Override
        public String toString() {
            return "ExistingUser[id=" + id + ", credentials=REDACTED]";
        }
    }

    record Delivery(
            UUID registrationId,
            UUID messageId,
            UUID leaseId,
            EncryptedNotificationPayload payload
    ) {
    }
}
