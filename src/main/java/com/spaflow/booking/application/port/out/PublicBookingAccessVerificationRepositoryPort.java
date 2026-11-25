package com.spaflow.booking.application.port.out;

import com.spaflow.booking.application.port.out.PublicBookingVerifiedContactRepositoryPort.VerifiedContact;
import com.spaflow.booking.domain.model.PublicBookingAccessVerification;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface PublicBookingAccessVerificationRepositoryPort {

    void create(
            UUID verificationId,
            VerifiedContact contact,
            String codeHash,
            Instant now,
            Instant expiresAt
    );

    Optional<PublicBookingAccessVerification> find(
            UUID tenantId,
            UUID bookingId,
            UUID verificationId
    );

    Optional<PublicBookingAccessVerification> findForUpdate(
            UUID tenantId,
            UUID bookingId,
            UUID verificationId
    );

    boolean registerFailedAttempt(
            UUID tenantId,
            UUID bookingId,
            UUID verificationId,
            Instant now
    );

    boolean markVerifiedAndConsumed(
            UUID tenantId,
            UUID bookingId,
            UUID verificationId,
            Instant now
    );

    boolean replaceCode(
            UUID tenantId,
            UUID bookingId,
            UUID verificationId,
            String newCodeHash,
            Instant newExpiresAt,
            Instant now,
            Instant resendAllowedBefore
    );
}
