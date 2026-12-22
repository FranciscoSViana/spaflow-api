package com.spaflow.tenant.application.port.in;

import com.spaflow.tenant.domain.model.TenantRegistrationStatus;
import com.spaflow.tenant.domain.model.RegistrationApplicantData;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface TenantRegistrationManagementUseCase {

    Page list(TenantRegistrationStatus status, int page, int size);

    Registration find(UUID registrationId);

    Registration approve(UUID registrationId);

    Registration reject(UUID registrationId, String reason);

    void resendInvitation(UUID registrationId);

    void activateOwner(
            UUID registrationId,
            String token,
            String password
    );

    record Registration(
            UUID id,
            String establishmentName,
            String requestedSlug,
            String segment,
            String ownerFullName,
            String ownerEmail,
            String phone,
            String commercialPhone,
            String city,
            String state,
            String description,
            String websiteUrl,
            String instagramUrl,
            String timezone,
            TenantRegistrationStatus status,
            Instant createdAt,
            Instant emailVerifiedAt,
            UUID reviewedByUserId,
            Instant reviewedAt,
            String rejectionReason,
            UUID approvedTenantId,
            String invitationDeliveryStatus,
            Instant invitationExpiresAt,
            Instant ownerActivatedAt,

            String postalCode,

            String addressLine,

            String addressNumber,

            String addressComplement,

            String neighborhood,

            RegistrationApplicantData applicant
    ) {

        public Registration(
                UUID id,
                String establishmentName,
                String requestedSlug,
                String segment,
                String ownerFullName,
                String ownerEmail,
                String phone,
                String commercialPhone,
                String city,
                String state,
                String description,
                String websiteUrl,
                String instagramUrl,
                String timezone,
                TenantRegistrationStatus status,
                Instant createdAt,
                Instant emailVerifiedAt,
                UUID reviewedByUserId,
                Instant reviewedAt,
                String rejectionReason,
                UUID approvedTenantId,
                String invitationDeliveryStatus,
                Instant invitationExpiresAt,
                Instant ownerActivatedAt
        ) {

            this(
                    id,
                    establishmentName,
                    requestedSlug,
                    segment,
                    ownerFullName,
                    ownerEmail,
                    phone,
                    commercialPhone,
                    city,
                    state,
                    description,
                    websiteUrl,
                    instagramUrl,
                    timezone,
                    status,
                    createdAt,
                    emailVerifiedAt,
                    reviewedByUserId,
                    reviewedAt,
                    rejectionReason,
                    approvedTenantId,
                    invitationDeliveryStatus,
                    invitationExpiresAt,
                    ownerActivatedAt,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null
            );
        }

        @Override
        public String toString() {

            return "Registration[id=" + id
                    + ", status=" + status + "]";
        }
    }

    record Page(
            List<Registration> content,
            int page,
            int size,
            long totalElements
    ) {
    }

    enum FailureReason {
        NOT_FOUND,
        INVALID_STATE,
        INVALID_ACTIVATION,
        INVITATION_UNAVAILABLE
    }

    final class ManagementException extends RuntimeException {

        private final FailureReason reason;

        public ManagementException(
                FailureReason reason,
                String message
        ) {
            super(message);
            this.reason = reason;
        }

        public FailureReason reason() {
            return reason;
        }
    }
}
