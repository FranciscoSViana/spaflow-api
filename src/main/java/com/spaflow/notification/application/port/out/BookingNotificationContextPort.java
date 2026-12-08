package com.spaflow.notification.application.port.out;

import com.spaflow.notification.domain.model.NotificationChannel;

import java.time.Instant;
import java.time.ZoneId;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

public interface BookingNotificationContextPort {

    Optional<BookingContext> findById(
            UUID tenantId,
            UUID bookingId
    );

    record BookingContext(
            UUID tenantId,
            UUID bookingId,
            long scheduleRevision,
            String status,
            String tenantName,
            String customerName,
            String customerEmail,
            String customerPhone,
            String serviceName,
            String professionalName,
            ZoneId zoneId,
            Instant start,
            Instant end,
            Instant expiresAt
    ) {

        public BookingContext {

            Objects.requireNonNull(tenantId);
            Objects.requireNonNull(bookingId);
            Objects.requireNonNull(status);
            Objects.requireNonNull(tenantName);
            Objects.requireNonNull(customerName);
            Objects.requireNonNull(serviceName);
            Objects.requireNonNull(professionalName);
            Objects.requireNonNull(zoneId);
            Objects.requireNonNull(start);
            Objects.requireNonNull(end);

            if (scheduleRevision < 0) {

                throw new IllegalArgumentException(
                        "Invalid booking schedule revision"
                );
            }

            if (!end.isAfter(start)) {

                throw new IllegalArgumentException(
                        "Invalid booking notification interval"
                );
            }
        }

        public String destination(
                NotificationChannel channel
        ) {

            Objects.requireNonNull(channel);

            String value = switch (channel) {

                case EMAIL -> customerEmail;

                case SMS -> customerPhone;
            };

            return value == null
                    ? null
                    : value.trim();
        }

        public boolean isPendingConfirmation() {

            return "PENDING_CONFIRMATION".equals(status);
        }

        public boolean isConfirmed() {

            return "CONFIRMED".equals(status);
        }

        public boolean isCancelled() {

            return "CANCELLED".equals(status);
        }

        @Override
        public String toString() {

            return "BookingContext["
                    + "tenantId=" + tenantId
                    + ", bookingId=" + bookingId
                    + ", scheduleRevision=" + scheduleRevision
                    + ", status=" + status
                    + ", content=REDACTED"
                    + "]";
        }
    }
}
