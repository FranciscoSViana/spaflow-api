package com.spaflow.customer.adapter.out.notification.sms;

import org.junit.jupiter.api.Test;

import java.net.URI;
import java.time.Duration;

import static org.assertj.core.api.Assertions.*;

class SmsNotificationPropertiesTest {

    private SmsNotificationProperties properties(
            String url,
            String path,
            String token,
            Duration connectTimeout,
            Duration readTimeout
    ) {

        return new SmsNotificationProperties(
                URI.create(url),
                path,
                token,
                connectTimeout,
                readTimeout
        );
    }

    private SmsNotificationProperties withUrl(
            String url
    ) {

        return properties(
                url,
                "/v1/messages",
                "test-token",
                Duration.ofSeconds(3),
                Duration.ofSeconds(5)
        );
    }

    @Test
    void shouldAcceptLocalHttp() {

        assertThatCode(
                () -> withUrl("http://127.0.0.1:8091")
        ).doesNotThrowAnyException();
    }

    @Test
    void shouldAcceptExternalHttps() {

        assertThatCode(
                () -> withUrl("https://sms.example.com")
        ).doesNotThrowAnyException();
    }

    @Test
    void shouldRejectExternalHttp() {

        assertThatThrownBy(
                () -> withUrl("http://sms.example.com")
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRejectCredentialsInUrl() {

        assertThatThrownBy(
                () -> withUrl(
                        "https://user:password@sms.example.com"
                )
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRejectQueryInBaseUrl() {

        assertThatThrownBy(
                () -> withUrl(
                        "https://sms.example.com?token=secret"
                )
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRejectAbsoluteMessagesPath() {

        assertThatThrownBy(
                () -> properties(
                        "https://sms.example.com",
                        "https://other.example.com/messages",
                        "test-token",
                        Duration.ofSeconds(3),
                        Duration.ofSeconds(5)
                )
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRejectInvalidToken() {

        assertThatThrownBy(
                () -> properties(
                        "https://sms.example.com",
                        "/v1/messages",
                        "token\r\nInjected: header",
                        Duration.ofSeconds(3),
                        Duration.ofSeconds(5)
                )
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRejectInvalidTimeout() {

        assertThatThrownBy(
                () -> properties(
                        "https://sms.example.com",
                        "/v1/messages",
                        "test-token",
                        Duration.ZERO,
                        Duration.ofSeconds(5)
                )
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRejectExcessiveTimeout() {

        assertThatThrownBy(
                () -> properties(
                        "https://sms.example.com",
                        "/v1/messages",
                        "test-token",
                        Duration.ofSeconds(3),
                        Duration.ofSeconds(60)
                )
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldNotExposeTokenInToString() {

        assertThat(
                withUrl("https://sms.example.com").toString()
        )
                .contains("REDACTED")
                .doesNotContain("test-token");
    }
}
