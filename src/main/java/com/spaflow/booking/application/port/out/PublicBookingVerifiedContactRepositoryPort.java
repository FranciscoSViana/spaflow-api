package com.spaflow.booking.application.port.out;

import com.spaflow.customer.domain.model.VerificationChannel;

import java.util.Optional;
import java.util.UUID;

public interface PublicBookingVerifiedContactRepositoryPort {

    Optional<VerifiedContact> find(
            UUID tenantId,
            UUID bookingId
    );

    record VerifiedContact(
            UUID tenantId,
            UUID bookingId,
            UUID originalVerificationId,
            String fullName,
            String email,
            String phone,
            VerificationChannel channel
    ) {

        public String destination() {

            return switch (channel) {
                case EMAIL -> email;
                case SMS -> phone;
            };
        }

        @Override
        public String toString() {

            return "VerifiedContact[" +
                    "tenantId=" + tenantId +
                    ", bookingId=" + bookingId +
                    ", originalVerificationId=" +
                    originalVerificationId +
                    ", channel=" + channel +
                    ", contact=[REDACTED]]";
        }
    }
}
