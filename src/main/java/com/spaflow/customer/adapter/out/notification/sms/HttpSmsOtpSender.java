package com.spaflow.customer.adapter.out.notification.sms;

import com.spaflow.customer.application.port.out.NotificationProviderException;
import com.spaflow.customer.application.port.out.SmsOtpSender;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.Instant;

@Component
@ConditionalOnProperty(
        prefix = "spaflow.public-booking.verification.outbox",
        name = "enabled",
        havingValue = "true"
)
public class HttpSmsOtpSender implements SmsOtpSender {

    private final RestClient restClient;

    private final SmsNotificationProperties properties;

    private final OtpSmsTemplate template;

    private final SmsFailureClassifier failureClassifier;

    public HttpSmsOtpSender(

            @Qualifier("smsRestClient")
            RestClient restClient,

            SmsNotificationProperties properties,

            OtpSmsTemplate template,

            SmsFailureClassifier failureClassifier
    ) {

        this.restClient = restClient;
        this.properties = properties;
        this.template = template;
        this.failureClassifier = failureClassifier;
    }

    @Override
    public void send(String phone, String code) {

        validatePhone(phone);

        validateCode(code);

        SmsMessageRequest request =
                new SmsMessageRequest(
                        phone,
                        template.body(code)
                );

        try {

            restClient.post()

                    .uri(properties.messagesPath())

                    .body(request)

                    .exchange((httpRequest, response) -> {

                        int status =
                                response.getStatusCode().value();

                        if (status != 202) {

                            String retryAfter = response

                                    .getHeaders()

                                    .getFirst(HttpHeaders.RETRY_AFTER);

                            throw failureClassifier.classifyStatus(

                                    status,

                                    retryAfter,

                                    Instant.now()
                            );
                        }

                        return null;
                    });

        } catch (ResourceAccessException exception) {

            throw failureClassifier
                    .classifyTransport(exception);

        } catch (RestClientException exception) {

            throw NotificationProviderException
                    .transientFailure(
                            "SMS_PROVIDER_ERROR"
                    );
        }
    }

    private void validatePhone(String phone) {

        if (phone == null ||
                !phone.matches("^\\+[1-9][0-9]{7,14}$")) {

            throw NotificationProviderException
                    .permanentFailure(
                            "SMS_INVALID_DESTINATION"
                    );
        }
    }

    private void validateCode(String code) {

        if (code == null ||
                !code.matches("[0-9]{6}")) {

            throw NotificationProviderException
                    .permanentFailure(
                            "SMS_INVALID_OTP"
                    );
        }
    }
}
