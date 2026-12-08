package com.spaflow.notification.domain;

import com.spaflow.notification.domain.exception
        .NotificationDomainException;
import com.spaflow.notification.domain.service
        .NotificationBackoffPolicy;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NotificationBackoffPolicyTest {

    private final NotificationBackoffPolicy policy =
            NotificationBackoffPolicy.defaults();

    @Test
    void shouldUseThirtySecondsForFirstRetry() {

        assertThat(policy.calculate(1))
                .isEqualTo(Duration.ofSeconds(30));
    }

    @Test
    void shouldUseTwoMinutesForSecondRetry() {

        assertThat(policy.calculate(2))
                .isEqualTo(Duration.ofMinutes(2));
    }

    @Test
    void shouldUseTenMinutesForThirdRetry() {

        assertThat(policy.calculate(3))
                .isEqualTo(Duration.ofMinutes(10));
    }

    @Test
    void shouldUseThirtyMinutesForFourthRetry() {

        assertThat(policy.calculate(4))
                .isEqualTo(Duration.ofMinutes(30));
    }

    @Test
    void shouldUseLastConfiguredDelayForAdditionalAttempts() {

        assertThat(policy.calculate(10))
                .isEqualTo(Duration.ofMinutes(30));
    }

    @Test
    void shouldRespectProviderRetryAfter() {

        assertThat(
                policy.calculate(
                        1,
                        Duration.ofMinutes(5)
                )
        ).isEqualTo(Duration.ofMinutes(5));
    }

    @Test
    void shouldPreserveConfiguredDelayWhenProviderDelayIsLower() {

        assertThat(
                policy.calculate(
                        2,
                        Duration.ofSeconds(10)
                )
        ).isEqualTo(Duration.ofMinutes(2));
    }

    @Test
    void shouldRejectInvalidAttemptNumber() {

        assertThatThrownBy(() ->
                policy.calculate(0)
        ).isInstanceOf(NotificationDomainException.class);
    }

    @Test
    void shouldRejectEmptyConfiguration() {

        assertThatThrownBy(() ->
                new NotificationBackoffPolicy(List.of())
        ).isInstanceOf(NotificationDomainException.class);
    }

    @Test
    void shouldRejectDecreasingBackoff() {

        assertThatThrownBy(() ->
                new NotificationBackoffPolicy(
                        List.of(
                                Duration.ofMinutes(5),
                                Duration.ofMinutes(1)
                        )
                )
        ).isInstanceOf(NotificationDomainException.class);
    }
}
