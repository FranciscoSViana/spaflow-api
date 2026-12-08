package com.spaflow.notification.domain;

import com.spaflow.notification.domain.exception
        .NotificationDomainException;
import com.spaflow.notification.domain.model.*;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NotificationAttemptTest {

    private static final Instant NOW =
            Instant.parse("2026-12-07T15:00:00Z");

    @Test
    void shouldCreateSuccessfulAttempt() {

        var claimed = createClaimedNotification();

        var attempt = NotificationAttempt.create(
                claimed,
                NotificationAttemptOutcome.SENT,
                null,
                NOW.plusSeconds(1)
        );

        assertThat(attempt.tenantId())
                .isEqualTo(claimed.tenantId());

        assertThat(attempt.notificationId())
                .isEqualTo(claimed.id());

        assertThat(attempt.attemptNumber())
                .isEqualTo(1);

        assertThat(attempt.claimToken())
                .isEqualTo(claimed.claimToken());

        assertThat(attempt.errorCode()).isNull();
    }

    @Test
    void shouldCreateRetryableFailureAttempt() {

        var attempt = NotificationAttempt.create(
                createClaimedNotification(),
                NotificationAttemptOutcome.RETRYABLE_FAILURE,
                "PROVIDER_UNAVAILABLE",
                NOW.plusSeconds(1)
        );

        assertThat(attempt.errorCode())
                .isEqualTo("PROVIDER_UNAVAILABLE");
    }

    @Test
    void shouldRequireErrorCodeForFailure() {

        assertThatThrownBy(() ->
                NotificationAttempt.create(
                        createClaimedNotification(),
                        NotificationAttemptOutcome.PERMANENT_FAILURE,
                        null,
                        NOW.plusSeconds(1)
                )
        ).isInstanceOf(NotificationDomainException.class);
    }

    @Test
    void shouldRejectErrorCodeForSuccessfulAttempt() {

        assertThatThrownBy(() ->
                NotificationAttempt.create(
                        createClaimedNotification(),
                        NotificationAttemptOutcome.SENT,
                        "PROVIDER_ERROR",
                        NOW.plusSeconds(1)
                )
        ).isInstanceOf(NotificationDomainException.class);
    }

    @Test
    void shouldRejectInvalidAttemptChronology() {

        assertThatThrownBy(() ->
                NotificationAttempt.create(
                        createClaimedNotification(),
                        NotificationAttemptOutcome.SENT,
                        null,
                        NOW.minusSeconds(1)
                )
        ).isInstanceOf(NotificationDomainException.class);
    }

    @Test
    void shouldRejectAttemptForPendingNotification() {

        assertThatThrownBy(() ->
                NotificationAttempt.create(
                        createPendingNotification(),
                        NotificationAttemptOutcome.SENT,
                        null,
                        NOW.plusSeconds(1)
                )
        ).isInstanceOf(NotificationDomainException.class);
    }

    private NotificationOutbox createClaimedNotification() {

        return createPendingNotification().claim(
                UUID.randomUUID(),
                Duration.ofSeconds(30),
                NOW
        );
    }

    private NotificationOutbox createPendingNotification() {

        return NotificationOutbox.create(
                UUID.randomUUID(),
                UUID.randomUUID(),
                NotificationEventType.BOOKING_CONFIRMED,
                NotificationChannel.EMAIL,
                NotificationReference.booking(
                        UUID.randomUUID(),
                        0
                ),
                UUID.randomUUID(),
                UUID.randomUUID().toString(),
                new EncryptedNotificationPayload(
                        "encrypted-payload",
                        "v1"
                ),
                5,
                NOW,
                NOW.plusSeconds(3600),
                NOW
        );
    }
}
