package com.spaflow.notification.adapter.out.delivery;

import com.spaflow.customer.application.port.out.NotificationProviderException;
import com.spaflow.notification.application.port.out.NotificationDeliveryException;

import java.util.Objects;

public final class NotificationProviderFailureMapper {

    private NotificationProviderFailureMapper() {
    }

    public static NotificationDeliveryException map(
            NotificationProviderException failure
    ) {

        Objects.requireNonNull(failure);

        if (!failure.isRetryable()) {

            return NotificationDeliveryException
                    .permanentFailure(
                            failure.errorCode()
                    );
        }

        return failure.retryAfter()

                .map(delay ->
                        NotificationDeliveryException
                                .retryableFailure(
                                        failure.errorCode(),
                                        delay
                                )
                )

                .orElseGet(() ->
                        NotificationDeliveryException
                                .retryableFailure(
                                        failure.errorCode()
                                )
                );
    }
}
