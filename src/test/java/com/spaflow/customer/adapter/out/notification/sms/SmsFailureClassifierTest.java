package com.spaflow.customer.adapter.out.notification.sms;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.web.client.ResourceAccessException;

import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class SmsFailureClassifierTest {

    private final SmsFailureClassifier classifier =
            new SmsFailureClassifier();

    @ParameterizedTest
    @CsvSource({

            "400, false, SMS_INVALID_REQUEST",

            "401, false, SMS_AUTH_FAILED",

            "403, false, SMS_AUTH_FAILED",

            "404, false, SMS_ENDPOINT_NOT_FOUND",

            "408, true, SMS_TIMEOUT",

            "422, false, SMS_INVALID_REQUEST",

            "425, true, SMS_TOO_EARLY",

            "429, true, SMS_RATE_LIMITED",

            "500, true, SMS_PROVIDER_UNAVAILABLE",

            "502, true, SMS_PROVIDER_UNAVAILABLE",

            "503, true, SMS_PROVIDER_UNAVAILABLE",

            "504, true, SMS_PROVIDER_UNAVAILABLE",

            "409, false, SMS_REQUEST_REJECTED",

            "302, false, SMS_UNEXPECTED_REDIRECT",

            "200, false, SMS_UNEXPECTED_STATUS"

    })
    void shouldClassifyHttpStatus(
            int status,
            boolean retryable,
            String errorCode
    ) {

        var result =
                classifier.classifyStatus(status);

        assertThat(result.isRetryable())
                .isEqualTo(retryable);

        assertThat(result.errorCode())
                .isEqualTo(errorCode);
    }

    @Test
    void shouldClassifyHttpTimeout() {

        var result = classifier.classifyTransport(
                new ResourceAccessException(
                        "Timeout",
                        new HttpTimeoutException("Timeout")
                )
        );

        assertThat(result.isRetryable()).isTrue();

        assertThat(result.errorCode())
                .isEqualTo("SMS_TIMEOUT");
    }

    @Test
    void shouldClassifySocketTimeout() {

        var result = classifier.classifyTransport(
                new ResourceAccessException(
                        "Timeout",
                        new SocketTimeoutException()
                )
        );

        assertThat(result.isRetryable()).isTrue();

        assertThat(result.errorCode())
                .isEqualTo("SMS_TIMEOUT");
    }

    @Test
    void shouldClassifyConnectionFailure() {

        var result = classifier.classifyTransport(
                new ResourceAccessException(
                        "Connection failed",
                        new ConnectException()
                )
        );

        assertThat(result.isRetryable()).isTrue();

        assertThat(result.errorCode())
                .isEqualTo("SMS_CONNECTION_FAILED");
    }

    @Test
    void shouldClassifyDnsFailure() {

        var result = classifier.classifyTransport(
                new ResourceAccessException(
                        "DNS failed",
                        new UnknownHostException()
                )
        );

        assertThat(result.isRetryable()).isTrue();

        assertThat(result.errorCode())
                .isEqualTo("SMS_CONNECTION_FAILED");
    }

    @Test
    void shouldClassifyUnknownTransportFailure() {

        var result = classifier.classifyTransport(
                new ResourceAccessException(
                        "Transport failed",
                        new IOException()
                )
        );

        assertThat(result.isRetryable()).isTrue();

        assertThat(result.errorCode())
                .isEqualTo("SMS_TRANSPORT_ERROR");
    }

    @Test
    void shouldNotExposeSensitiveInformation() {

        var result = classifier.classifyTransport(
                new ResourceAccessException(
                        "Failed sending 123456 to +5511999999999",
                        new IOException("secret-token")
                )
        );

        assertThat(result.getMessage())

                .isEqualTo("SMS_TRANSPORT_ERROR")

                .doesNotContain("123456")

                .doesNotContain("+5511999999999")

                .doesNotContain("secret-token");

        assertThat(result.getCause()).isNull();
    }

    @Test
    void shouldPreserveRateLimitRetryAfter() {

        var result = classifier.classifyStatus(

                429,

                "10",

                Instant.now()
        );

        assertThat(result.isRetryable()).isTrue();

        assertThat(result.errorCode())
                .isEqualTo("SMS_RATE_LIMITED");

        assertThat(result.retryAfter())
                .contains(Duration.ofSeconds(10));
    }

    @Test
    void shouldPreserveUnavailableRetryAfter() {

        var result = classifier.classifyStatus(

                503,

                "30",

                Instant.now()
        );

        assertThat(result.isRetryable()).isTrue();

        assertThat(result.retryAfter())
                .contains(Duration.ofSeconds(30));
    }

    @Test
    void shouldIgnoreRetryAfterForPermanentFailure() {

        var result = classifier.classifyStatus(

                400,

                "10",

                Instant.now()
        );

        assertThat(result.isRetryable()).isFalse();

        assertThat(result.retryAfter()).isEmpty();
    }

    @Test
    void shouldFallbackWhenRetryAfterIsInvalid() {

        var result = classifier.classifyStatus(

                429,

                "invalid",

                Instant.now()
        );

        assertThat(result.isRetryable()).isTrue();

        assertThat(result.retryAfter()).isEmpty();
    }

    @Test
    void shouldFallbackWhenRetryAfterIsMissing() {

        var result = classifier.classifyStatus(

                503,

                null,

                Instant.now()
        );

        assertThat(result.isRetryable()).isTrue();

        assertThat(result.retryAfter()).isEmpty();
    }
}
