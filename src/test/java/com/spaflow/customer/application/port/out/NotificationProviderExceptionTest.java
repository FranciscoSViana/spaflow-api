package com.spaflow.customer.application.port.out;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NotificationProviderExceptionTest {

    @Test
    void shouldClassifyTransientFailure() {

        var exception =
                NotificationProviderException.transientFailure(
                        "PROVIDER_TIMEOUT"
                );

        assertThat(exception.isRetryable()).isTrue();

        assertThat(exception.failureType())
                .isEqualTo(NotificationFailureType.TRANSIENT);

        assertThat(exception.errorCode())
                .isEqualTo("PROVIDER_TIMEOUT");
    }

    @Test
    void shouldClassifyPermanentFailure() {

        var exception =
                NotificationProviderException.permanentFailure(
                        "INVALID_DESTINATION"
                );

        assertThat(exception.isRetryable()).isFalse();

        assertThat(exception.failureType())
                .isEqualTo(NotificationFailureType.PERMANENT);
    }

    @Test
    void shouldRejectUnsafeErrorCode() {

        assertThatThrownBy(
                () -> NotificationProviderException
                        .permanentFailure("cliente@example.com")
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRejectNullErrorCode() {

        assertThatThrownBy(
                () -> NotificationProviderException
                        .transientFailure(null)
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRejectErrorCodeAboveMaximumLength() {

        assertThatThrownBy(
                () -> NotificationProviderException
                        .transientFailure("A".repeat(65))
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldSupportRetryAfter() {

        var exception =
                NotificationProviderException.transientFailure(

                        "SMS_RATE_LIMITED",

                        Duration.ofSeconds(10)
                );

        assertThat(exception.isRetryable())
                .isTrue();

        assertThat(exception.retryAfter())
                .contains(Duration.ofSeconds(10));
    }

    @Test
    void shouldNotRequireRetryAfter() {

        var exception =
                NotificationProviderException.transientFailure(
                        "PROVIDER_UNAVAILABLE"
                );

        assertThat(exception.retryAfter())
                .isEmpty();
    }

    @Test
    void shouldRejectNegativeRetryAfter() {

        assertThatThrownBy(
                () -> NotificationProviderException.transientFailure(

                        "SMS_RATE_LIMITED",

                        Duration.ofSeconds(-1)
                )
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRejectNullExplicitRetryAfter() {

        assertThatThrownBy(
                () -> NotificationProviderException.transientFailure(

                        "SMS_RATE_LIMITED",

                        null
                )
        ).isInstanceOf(NullPointerException.class);
    }

    @Test
    void shouldNotDefineRetryAfterForPermanentFailure() {

        var exception =
                NotificationProviderException.permanentFailure(
                        "SMS_INVALID_REQUEST"
                );

        assertThat(exception.retryAfter())
                .isEmpty();
    }
}
