package com.spaflow.notification.adapter.out.delivery.sms;

import com.spaflow.customer.adapter.out.notification.sms.SmsFailureClassifier;
import com.spaflow.notification.adapter.out.delivery.NotificationProviderFailureMapper;
import com.spaflow.notification.application.port.out.NotificationChannelSender;
import com.spaflow.notification.application.port.out.NotificationDeliveryException;
import com.spaflow.notification.domain.model.NotificationChannel;
import com.spaflow.notification.domain.model.NotificationMessage;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Component
@ConditionalOnProperty(
        prefix = "spaflow.notification.delivery.sms",
        name = "enabled",
        havingValue = "true"
)
public class HttpSmsNotificationSender
        implements NotificationChannelSender {

    private final RestClient restClient;

    private final OperationalSmsProperties properties;

    private final SmsFailureClassifier failureClassifier;

    public HttpSmsNotificationSender(

            @Qualifier("operationalSmsRestClient")
            RestClient restClient,

            OperationalSmsProperties properties,

            SmsFailureClassifier failureClassifier
    ) {

        this.restClient =
                Objects.requireNonNull(restClient);

        this.properties =
                Objects.requireNonNull(properties);

        this.failureClassifier =
                Objects.requireNonNull(failureClassifier);
    }

    @Override
    public NotificationChannel channel() {

        return NotificationChannel.SMS;
    }

    @Override
    public void send(
            UUID tenantId,
            UUID notificationId,
            NotificationMessage notification
    ) {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(notificationId);
        Objects.requireNonNull(notification);

        if (notification.channel() != channel()) {

            throw NotificationDeliveryException
                    .permanentFailure(
                            "SMS_INVALID_CHANNEL"
                    );
        }

        validateDestination(
                notification.destination()
        );

        OperationalSmsMessageRequest request =
                new OperationalSmsMessageRequest(
                        notification.destination(),
                        notification.body()
                );

        try {

            restClient.post()

                    .uri(properties.messagesPath())

                    .header(
                            "Idempotency-Key",
                            notificationId.toString()
                    )

                    .body(request)

                    .exchange((httpRequest, response) -> {

                        int status =
                                response.getStatusCode().value();

                        if (status != 202) {

                            String retryAfter =
                                    response.getHeaders()

                                            .getFirst(
                                                    HttpHeaders.RETRY_AFTER
                                            );

                            throw NotificationProviderFailureMapper.map(

                                    failureClassifier.classifyStatus(
                                            status,
                                            retryAfter,
                                            Instant.now()
                                    )
                            );
                        }

                        return null;
                    });

        } catch (ResourceAccessException exception) {

            throw NotificationProviderFailureMapper.map(
                    failureClassifier.classifyTransport(
                            exception
                    )
            );

        } catch (RestClientException exception) {

            throw NotificationDeliveryException
                    .retryableFailure(
                            "SMS_PROVIDER_ERROR"
                    );
        }
    }

    private void validateDestination(
            String destination
    ) {

        if (destination == null
                || !destination.matches(
                "^\\+[1-9][0-9]{7,14}$"
        )) {

            throw NotificationDeliveryException
                    .permanentFailure(
                            "SMS_INVALID_DESTINATION"
                    );
        }
    }
}
