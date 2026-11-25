package com.spaflow.customer.adapter.out.notification.sms;

import com.spaflow.customer.application.port.out.NotificationProviderException;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

@Component
public class SmsFailureClassifier {

    public NotificationProviderException classifyStatus(int status) {

        return switch (status) {

            case 400, 422 -> permanent("SMS_INVALID_REQUEST");

            case 401, 403 -> permanent("SMS_AUTH_FAILED");

            case 404 -> permanent("SMS_ENDPOINT_NOT_FOUND");

            case 408 -> retryable("SMS_TIMEOUT");

            case 425 -> retryable("SMS_TOO_EARLY");

            case 429 -> retryable("SMS_RATE_LIMITED");

            default -> classifyOtherStatus(status);
        };
    }

    public NotificationProviderException classifyStatus(
            int status,
            String retryAfterHeader,
            Instant now
    ) {

        NotificationProviderException failure =
                classifyStatus(status);

        if (!failure.isRetryable()) {

            return failure;
        }

        if (status != 429 && status != 503) {

            return failure;
        }

        return SmsRetryAfterParser

                .parse(retryAfterHeader, now)

                .map(delay ->
                        withRetryAfter(failure, delay)
                )

                .orElse(failure);
    }

    private NotificationProviderException withRetryAfter(
            NotificationProviderException failure,
            Duration delay
    ) {

        return NotificationProviderException.transientFailure(

                failure.errorCode(),

                delay
        );
    }

    private NotificationProviderException classifyOtherStatus(
            int status
    ) {

        if (status >= 500 && status <= 599) {

            return retryable(
                    "SMS_PROVIDER_UNAVAILABLE"
            );
        }

        if (status >= 400 && status <= 499) {

            return permanent(
                    "SMS_REQUEST_REJECTED"
            );
        }

        if (status >= 300 && status <= 399) {

            return permanent(
                    "SMS_UNEXPECTED_REDIRECT"
            );
        }

        return permanent(
                "SMS_UNEXPECTED_STATUS"
        );
    }

    public NotificationProviderException classifyTransport(
            ResourceAccessException exception
    ) {

        Set<Throwable> visited =
                Collections.newSetFromMap(
                        new IdentityHashMap<>()
                );

        Throwable current = exception;

        boolean connectionFailed = false;

        while (current != null &&
                visited.add(current)) {

            if (current instanceof HttpTimeoutException ||
                    current instanceof SocketTimeoutException) {

                return retryable("SMS_TIMEOUT");
            }

            if (current instanceof ConnectException ||
                    current instanceof UnknownHostException) {

                connectionFailed = true;
            }

            current = current.getCause();
        }

        if (connectionFailed) {

            return retryable(
                    "SMS_CONNECTION_FAILED"
            );
        }

        return retryable(
                "SMS_TRANSPORT_ERROR"
        );
    }

    private NotificationProviderException permanent(
            String errorCode
    ) {

        return NotificationProviderException
                .permanentFailure(errorCode);
    }

    private NotificationProviderException retryable(
            String errorCode
    ) {

        return NotificationProviderException
                .transientFailure(errorCode);
    }
}
