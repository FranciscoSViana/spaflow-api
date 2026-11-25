package com.spaflow.customer.adapter.out.notification.sms;

import com.spaflow.customer.application.port.out.NotificationProviderException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

class HttpSmsOtpSenderTest {

    private static final String BASE_URL =
            "http://127.0.0.1:8091";

    private static final String ENDPOINT =
            BASE_URL + "/v1/messages";

    private static final String PHONE =
            "+5511999999999";

    private static final String CODE =
            "123456";

    private static final String TOKEN =
            "test-token";

    private MockRestServiceServer server;

    private HttpSmsOtpSender adapter;

    @BeforeEach
    void setUp() {

        var properties = new SmsNotificationProperties(

                URI.create(BASE_URL),

                "/v1/messages",

                TOKEN,

                Duration.ofSeconds(3),

                Duration.ofSeconds(5)
        );

        RestClient.Builder builder =
                RestClient.builder()

                        .baseUrl(BASE_URL)

                        .defaultHeader(
                                HttpHeaders.AUTHORIZATION,
                                "Bearer " + TOKEN
                        )

                        .defaultHeader(
                                HttpHeaders.CONTENT_TYPE,
                                MediaType.APPLICATION_JSON_VALUE
                        )

                        .defaultHeader(
                                HttpHeaders.ACCEPT,
                                MediaType.APPLICATION_JSON_VALUE
                        );

        server = MockRestServiceServer
                .bindTo(builder)
                .build();

        adapter = new HttpSmsOtpSender(

                builder.build(),

                properties,

                new OtpSmsTemplate(),

                new SmsFailureClassifier()
        );
    }

    @Test
    void shouldSendOtpSms() {

        server.expect(requestTo(ENDPOINT))

                .andExpect(method(HttpMethod.POST))

                .andExpect(
                        header(
                                HttpHeaders.AUTHORIZATION,
                                "Bearer " + TOKEN
                        )
                )

                .andExpect(
                        content().contentTypeCompatibleWith(
                                MediaType.APPLICATION_JSON
                        )
                )

                .andExpect(
                        jsonPath("$.to").value(PHONE)
                )

                .andExpect(
                        jsonPath("$.message").value(
                                new OtpSmsTemplate().body(CODE)
                        )
                )

                .andRespond(
                        withStatus(HttpStatusCode.valueOf(202))
                                .contentType(MediaType.APPLICATION_JSON)
                                .body("""
                                        {
                                          "messageId": "local-sms-001",
                                          "status": "ACCEPTED"
                                        }
                                        """)
                );

        adapter.send(PHONE, CODE);

        server.verify();
    }

    @Test
    void shouldPreserveLeadingZeros() {

        server.expect(requestTo(ENDPOINT))

                .andExpect(
                        jsonPath("$.message").value(
                                new OtpSmsTemplate().body("000123")
                        )
                )

                .andRespond(
                        withStatus(HttpStatusCode.valueOf(202))
                );

        adapter.send(PHONE, "000123");

        server.verify();
    }

    @Test
    void shouldRejectInvalidPhone() {

        assertThatThrownBy(
                () -> adapter.send("11999999999", CODE)
        )

                .isInstanceOfSatisfying(
                        NotificationProviderException.class,
                        exception -> {

                            assertThat(exception.isRetryable())
                                    .isFalse();

                            assertThat(exception.errorCode())
                                    .isEqualTo(
                                            "SMS_INVALID_DESTINATION"
                                    );
                        }
                );

        server.verify();
    }

    @Test
    void shouldRejectInvalidOtp() {

        assertThatThrownBy(
                () -> adapter.send(PHONE, "12345")
        )

                .isInstanceOf(NotificationProviderException.class)

                .hasMessage("SMS_INVALID_OTP");

        server.verify();
    }

    @ParameterizedTest
    @CsvSource({

            "400, false, SMS_INVALID_REQUEST",

            "401, false, SMS_AUTH_FAILED",

            "403, false, SMS_AUTH_FAILED",

            "429, true, SMS_RATE_LIMITED",

            "503, true, SMS_PROVIDER_UNAVAILABLE",

            "302, false, SMS_UNEXPECTED_REDIRECT",

            "200, false, SMS_UNEXPECTED_STATUS"

    })
    void shouldClassifyProviderResponse(

            int status,

            boolean retryable,

            String errorCode
    ) {

        server.expect(requestTo(ENDPOINT))

                .andExpect(method(HttpMethod.POST))

                .andRespond(
                        withStatus(
                                HttpStatusCode.valueOf(status)
                        )
                                .contentType(MediaType.APPLICATION_JSON)
                                .body("""
                                        {
                                          "error": "Provider error"
                                        }
                                        """)
                );

        assertThatThrownBy(
                () -> adapter.send(PHONE, CODE)
        )

                .isInstanceOfSatisfying(
                        NotificationProviderException.class,
                        exception -> {

                            assertThat(exception.isRetryable())
                                    .isEqualTo(retryable);

                            assertThat(exception.errorCode())
                                    .isEqualTo(errorCode);
                        }
                );

        server.verify();
    }

    @Test
    void shouldClassifyNetworkTimeout() {

        server.expect(requestTo(ENDPOINT))

                .andRespond(request -> {

                    throw new SocketTimeoutException(
                            "Simulated timeout"
                    );
                });

        assertThatThrownBy(
                () -> adapter.send(PHONE, CODE)
        )

                .isInstanceOfSatisfying(
                        NotificationProviderException.class,
                        exception -> {

                            assertThat(exception.isRetryable())
                                    .isTrue();

                            assertThat(exception.errorCode())
                                    .isEqualTo("SMS_TIMEOUT");
                        }
                );

        server.verify();
    }

    @Test
    void shouldClassifyConnectionFailure() {

        server.expect(requestTo(ENDPOINT))

                .andRespond(request -> {

                    throw new ConnectException(
                            "Connection refused"
                    );
                });

        assertThatThrownBy(
                () -> adapter.send(PHONE, CODE)
        )

                .isInstanceOfSatisfying(
                        NotificationProviderException.class,
                        exception -> {

                            assertThat(exception.isRetryable())
                                    .isTrue();

                            assertThat(exception.errorCode())
                                    .isEqualTo(
                                            "SMS_CONNECTION_FAILED"
                                    );
                        }
                );

        server.verify();
    }

    @Test
    void shouldNotExposeProviderResponseBody() {

        server.expect(requestTo(ENDPOINT))

                .andRespond(
                        withStatus(HttpStatusCode.valueOf(400))

                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )

                                .body("""
                                        {
                                          "phone": "+5511999999999",
                                          "code": "123456",
                                          "token": "test-token"
                                        }
                                        """)
                );

        assertThatThrownBy(
                () -> adapter.send(PHONE, CODE)
        )

                .isInstanceOfSatisfying(
                        NotificationProviderException.class,
                        exception -> {

                            assertThat(exception.getMessage())

                                    .isEqualTo("SMS_INVALID_REQUEST")

                                    .doesNotContain(PHONE)

                                    .doesNotContain(CODE)

                                    .doesNotContain(TOKEN);

                            assertThat(exception.getCause())
                                    .isNull();
                        }
                );

        server.verify();
    }

    @Test
    void shouldNotExposeRequestInToString() {

        var request = new SmsMessageRequest(
                PHONE,
                CODE
        );

        assertThat(request.toString())

                .contains("REDACTED")

                .doesNotContain(PHONE)

                .doesNotContain(CODE);
    }

    @Test
    void shouldPropagateRateLimitRetryAfter() {

        server.expect(requestTo(ENDPOINT))

                .andExpect(method(HttpMethod.POST))

                .andRespond(

                        withStatus(
                                HttpStatusCode.valueOf(429)
                        )

                                .header(
                                        HttpHeaders.RETRY_AFTER,
                                        "10"
                                )
                );

        assertThatThrownBy(
                () -> adapter.send(PHONE, CODE)
        ).isInstanceOfSatisfying(

                NotificationProviderException.class,

                exception -> {

                    assertThat(exception.isRetryable())
                            .isTrue();

                    assertThat(exception.errorCode())
                            .isEqualTo("SMS_RATE_LIMITED");

                    assertThat(exception.retryAfter())
                            .contains(Duration.ofSeconds(10));
                }
        );

        server.verify();
    }

    @Test
    void shouldPropagateUnavailableRetryAfter() {

        server.expect(requestTo(ENDPOINT))

                .andRespond(

                        withStatus(
                                HttpStatusCode.valueOf(503)
                        )

                                .header(
                                        HttpHeaders.RETRY_AFTER,
                                        "30"
                                )
                );

        assertThatThrownBy(
                () -> adapter.send(PHONE, CODE)
        ).isInstanceOfSatisfying(

                NotificationProviderException.class,

                exception -> {

                    assertThat(exception.isRetryable())
                            .isTrue();

                    assertThat(exception.retryAfter())
                            .contains(Duration.ofSeconds(30));
                }
        );

        server.verify();
    }
}
