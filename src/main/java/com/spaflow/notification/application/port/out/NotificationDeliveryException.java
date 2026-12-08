package com.spaflow.notification.application.port.out;

import java.time.Duration;
import java.util.Optional;

public final class NotificationDeliveryException
        extends RuntimeException {

    private final boolean retryable;

    private final String errorCode;

    private final Duration retryAfter;

    private NotificationDeliveryException(
            boolean retryable,
            String errorCode,
            Duration retryAfter
    ) {

        super(validateErrorCode(errorCode));

        if (retryAfter != null
                && retryAfter.isNegative()) {

            throw new IllegalArgumentException(
                    "Invalid provider retry delay"
            );
        }

        if (!retryable && retryAfter != null) {

            throw new IllegalArgumentException(
                    "Permanent failure cannot have retry delay"
            );
        }

        this.retryable = retryable;
        this.errorCode = errorCode;
        this.retryAfter = retryAfter;
    }

    public static NotificationDeliveryException
    retryableFailure(String errorCode) {

        return new NotificationDeliveryException(
                true,
                errorCode,
                null
        );
    }

    public static NotificationDeliveryException
    retryableFailure(
            String errorCode,
            Duration retryAfter
    ) {

        return new NotificationDeliveryException(
                true,
                errorCode,
                retryAfter
        );
    }

    public static NotificationDeliveryException
    permanentFailure(String errorCode) {

        return new NotificationDeliveryException(
                false,
                errorCode,
                null
        );
    }

    public boolean isRetryable() {

        return retryable;
    }

    public String errorCode() {

        return errorCode;
    }

    public Optional<Duration> retryAfter() {

        return Optional.ofNullable(retryAfter);
    }

    private static String validateErrorCode(
            String errorCode
    ) {

        if (errorCode == null
                || !errorCode.matches("[A-Z0-9_]{1,64}")) {

            throw new IllegalArgumentException(
                    "Invalid provider error code"
            );
        }

        return errorCode;
    }
}
