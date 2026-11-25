package com.spaflow.customer.application.port.out;

import java.time.Duration;
import java.util.Objects;
import java.util.Optional;

public final class NotificationProviderException
        extends RuntimeException {

    private final NotificationFailureType failureType;

    private final String errorCode;

    private final Duration retryAfter;

    private NotificationProviderException(
            NotificationFailureType failureType,
            String errorCode,
            Duration retryAfter
    ) {

        super(validateErrorCode(errorCode));

        this.failureType =
                Objects.requireNonNull(failureType);

        this.errorCode = errorCode;

        if (retryAfter != null &&
                retryAfter.isNegative()) {

            throw new IllegalArgumentException(
                    "Invalid retry-after duration"
            );
        }

        if (failureType == NotificationFailureType.PERMANENT &&
                retryAfter != null) {

            throw new IllegalArgumentException(
                    "Permanent failure cannot define retry-after"
            );
        }

        this.retryAfter = retryAfter;
    }

    public static NotificationProviderException transientFailure(
            String errorCode
    ) {

        return new NotificationProviderException(

                NotificationFailureType.TRANSIENT,

                errorCode,

                null
        );
    }

    public static NotificationProviderException transientFailure(
            String errorCode,
            Duration retryAfter
    ) {

        return new NotificationProviderException(

                NotificationFailureType.TRANSIENT,

                errorCode,

                Objects.requireNonNull(retryAfter)
        );
    }

    public static NotificationProviderException permanentFailure(
            String errorCode
    ) {

        return new NotificationProviderException(

                NotificationFailureType.PERMANENT,

                errorCode,

                null
        );
    }

    public NotificationFailureType failureType() {

        return failureType;
    }

    public String errorCode() {

        return errorCode;
    }

    public boolean isRetryable() {

        return failureType ==
                NotificationFailureType.TRANSIENT;
    }

    public Optional<Duration> retryAfter() {

        return Optional.ofNullable(retryAfter);
    }

    private static String validateErrorCode(
            String errorCode
    ) {

        if (errorCode == null ||
                !errorCode.matches("[A-Z0-9_]{1,64}")) {

            throw new IllegalArgumentException(
                    "Invalid notification error code"
            );
        }

        return errorCode;
    }
}
