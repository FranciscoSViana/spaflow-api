package com.spaflow.notification.domain.model;

import com.spaflow.notification.domain.exception
        .NotificationDomainException;

import java.time.Instant;
import java.util.Objects;

final class NotificationValidation {

    private NotificationValidation() {
    }

    static String requiredText(
            String value,
            int maxLength,
            String field
    ) {

        if (value == null
                || value.isBlank()
                || value.length() > maxLength) {

            throw new NotificationDomainException(
                    "Invalid " + field
            );
        }

        return value;
    }

    static String errorCode(String value) {

        if (value == null
                || !value.matches("[A-Z0-9_]{1,64}")) {

            throw new NotificationDomainException(
                    "Invalid notification error code"
            );
        }

        return value;
    }

    static void requireChronology(
            Instant createdAt,
            Instant updatedAt
    ) {

        Objects.requireNonNull(
                createdAt,
                "createdAt is required"
        );

        Objects.requireNonNull(
                updatedAt,
                "updatedAt is required"
        );

        if (updatedAt.isBefore(createdAt)) {

            throw new NotificationDomainException(
                    "Invalid notification chronology"
            );
        }
    }

    static void require(
            boolean condition,
            String message
    ) {

        if (!condition) {

            throw new NotificationDomainException(message);
        }
    }
}
