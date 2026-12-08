package com.spaflow.notification.domain;

import com.spaflow.notification.domain.exception.NotificationDomainException;
import com.spaflow.notification.domain.model.*;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NotificationOutboxTest {

    private static final Instant NOW = Instant.parse("2026-12-07T15:00:00Z");

    private static final Duration LEASE = Duration.ofSeconds(30);

    private final UUID tenantId = UUID.randomUUID();

    private final UUID claimToken = UUID.randomUUID();

    @Test
    void shouldCreatePendingNotification() {

        var notification = createNotification(5);

        assertThat(notification.status())
                .isEqualTo(NotificationStatus.PENDING);

        assertThat(notification.attempts()).isZero();

        assertThat(notification.claimToken()).isNull();

        assertThat(notification.finishedAt()).isNull();
    }

    @Test
    void shouldClaimPendingNotification() {

        var claimed = claim(createNotification(5));

        assertThat(claimed.status())
                .isEqualTo(NotificationStatus.PROCESSING);

        assertThat(claimed.attempts()).isEqualTo(1);

        assertThat(claimed.claimToken())
                .isEqualTo(claimToken);

        assertThat(claimed.lockedUntil())
                .isEqualTo(NOW.plus(LEASE));
    }

    @Test
    void shouldRejectClaimBeforeScheduledTime() {

        var notification = createNotification(5);

        assertThatThrownBy(() ->
                notification.claim(
                        claimToken,
                        LEASE,
                        NOW.minusSeconds(1)
                )
        ).isInstanceOf(NotificationDomainException.class);
    }

    @Test
    void shouldRejectClaimAtExpiration() {

        var notification = createNotification(5);

        assertThatThrownBy(() ->
                notification.claim(
                        claimToken,
                        LEASE,
                        notification.expiresAt()
                )
        ).isInstanceOf(NotificationDomainException.class);
    }

    @Test
    void shouldRejectClaimWhenAlreadyProcessing() {

        var claimed = claim(createNotification(5));

        assertThatThrownBy(() ->
                claimed.claim(
                        UUID.randomUUID(),
                        LEASE,
                        NOW.plusSeconds(1)
                )
        ).isInstanceOf(NotificationDomainException.class);
    }

    @Test
    void shouldMarkSentWithValidClaim() {

        var claimed = claim(createNotification(5));

        var sent = claimed.markSent(
                claimToken,
                NOW.plusSeconds(1)
        );

        assertThat(sent.status())
                .isEqualTo(NotificationStatus.SENT);

        assertThat(sent.sentAt())
                .isEqualTo(NOW.plusSeconds(1));

        assertThat(sent.finishedAt())
                .isEqualTo(sent.sentAt());

        assertThat(sent.claimToken()).isNull();

        assertThat(sent.lockedUntil()).isNull();
    }

    @Test
    void shouldRejectWrongClaimToken() {

        var claimed = claim(createNotification(5));

        assertThatThrownBy(() ->
                claimed.markSent(
                        UUID.randomUUID(),
                        NOW.plusSeconds(1)
                )
        ).isInstanceOf(NotificationDomainException.class);
    }

    @Test
    void shouldRejectExpiredClaimToken() {

        var claimed = claim(createNotification(5));

        assertThatThrownBy(() ->
                claimed.markSent(
                        claimToken,
                        NOW.plus(LEASE)
                )
        ).isInstanceOf(NotificationDomainException.class);
    }

    @Test
    void shouldScheduleRetry() {

        var claimed = claim(createNotification(5));

        var retry = claimed.scheduleRetry(
                claimToken,
                NOW.plusSeconds(31),
                "PROVIDER_UNAVAILABLE",
                NOW.plusSeconds(1)
        );

        assertThat(retry.status())
                .isEqualTo(NotificationStatus.RETRY);

        assertThat(retry.attempts()).isEqualTo(1);

        assertThat(retry.claimToken()).isNull();

        assertThat(retry.lastErrorCode())
                .isEqualTo("PROVIDER_UNAVAILABLE");
    }

    @Test
    void shouldRejectRetryBeforeScheduledTime() {

        var retry = claim(createNotification(5))
                .scheduleRetry(
                        claimToken,
                        NOW.plusSeconds(31),
                        "PROVIDER_UNAVAILABLE",
                        NOW.plusSeconds(1)
                );

        assertThat(retry.canBeClaimed(
                NOW.plusSeconds(30)
        )).isFalse();
    }

    @Test
    void shouldClaimRetryWhenDue() {

        var retry = claim(createNotification(5))
                .scheduleRetry(
                        claimToken,
                        NOW.plusSeconds(31),
                        "PROVIDER_UNAVAILABLE",
                        NOW.plusSeconds(1)
                );

        var claimedAgain = retry.claim(
                UUID.randomUUID(),
                LEASE,
                NOW.plusSeconds(31)
        );

        assertThat(claimedAgain.attempts())
                .isEqualTo(2);

        assertThat(claimedAgain.status())
                .isEqualTo(NotificationStatus.PROCESSING);
    }

    @Test
    void shouldFailWhenAttemptsAreExhausted() {

        var claimed = claim(createNotification(1));

        var failed = claimed.scheduleRetry(
                claimToken,
                NOW.plusSeconds(31),
                "PROVIDER_UNAVAILABLE",
                NOW.plusSeconds(1)
        );

        assertThat(failed.status())
                .isEqualTo(NotificationStatus.FAILED);

        assertThat(failed.hasRemainingAttempts())
                .isFalse();
    }

    @Test
    void shouldFailWhenRetryExceedsExpiration() {

        var claimed = claim(createNotification(5));

        var failed = claimed.scheduleRetry(
                claimToken,
                claimed.expiresAt(),
                "PROVIDER_UNAVAILABLE",
                NOW.plusSeconds(1)
        );

        assertThat(failed.status())
                .isEqualTo(NotificationStatus.FAILED);

        assertThat(failed.lastErrorCode())
                .isEqualTo("RETRY_WINDOW_EXHAUSTED");
    }

    @Test
    void shouldMarkPermanentFailure() {

        var failed = claim(createNotification(5))
                .markFailed(
                        claimToken,
                        "INVALID_DESTINATION",
                        NOW.plusSeconds(1)
                );

        assertThat(failed.status())
                .isEqualTo(NotificationStatus.FAILED);

        assertThat(failed.finishedAt()).isNotNull();
    }

    @Test
    void shouldCancelPendingNotification() {

        var cancelled = createNotification(5)
                .cancelPending(
                        "NOTIFICATION_DISABLED",
                        NOW.plusSeconds(1)
                );

        assertThat(cancelled.status())
                .isEqualTo(NotificationStatus.CANCELLED);

        assertThat(cancelled.attempts()).isZero();
    }

    @Test
    void shouldCancelClaimedNotification() {

        var cancelled = claim(createNotification(5))
                .cancelClaimed(
                        claimToken,
                        "BOOKING_NOT_ELIGIBLE",
                        NOW.plusSeconds(1)
                );

        assertThat(cancelled.status())
                .isEqualTo(NotificationStatus.CANCELLED);

        assertThat(cancelled.claimToken()).isNull();
    }

    @Test
    void shouldCancelExpiredNotification() {

        var notification = createNotification(5);

        var cancelled = notification.cancelExpired(
                notification.expiresAt()
        );

        assertThat(cancelled.status())
                .isEqualTo(NotificationStatus.CANCELLED);

        assertThat(cancelled.lastErrorCode())
                .isEqualTo("NOTIFICATION_EXPIRED");
    }

    @Test
    void shouldRecoverExpiredClaim() {

        var claimed = claim(createNotification(5));

        var recovered = claimed.recoverExpiredClaim(
                NOW.plusSeconds(60),
                NOW.plusSeconds(30)
        );

        assertThat(recovered.status())
                .isEqualTo(NotificationStatus.RETRY);

        assertThat(recovered.attempts())
                .isEqualTo(1);

        assertThat(recovered.lastErrorCode())
                .isEqualTo("LEASE_EXPIRED");
    }

    @Test
    void shouldRejectRecoveryOfActiveClaim() {

        var claimed = claim(createNotification(5));

        assertThatThrownBy(() ->
                claimed.recoverExpiredClaim(
                        NOW.plusSeconds(60),
                        NOW.plusSeconds(10)
                )
        ).isInstanceOf(NotificationDomainException.class);
    }

    @Test
    void shouldFailExpiredClaimAtAttemptLimit() {

        var claimed = claim(createNotification(1));

        var failed = claimed.recoverExpiredClaim(
                NOW.plusSeconds(60),
                NOW.plusSeconds(30)
        );

        assertThat(failed.status())
                .isEqualTo(NotificationStatus.FAILED);
    }

    @Test
    void shouldRejectClaimForTerminalNotification() {

        var sent = claim(createNotification(5))
                .markSent(
                        claimToken,
                        NOW.plusSeconds(1)
                );

        assertThatThrownBy(() ->
                sent.claim(
                        UUID.randomUUID(),
                        LEASE,
                        NOW.plusSeconds(2)
                )
        ).isInstanceOf(NotificationDomainException.class);
    }

    @Test
    void shouldRejectInvalidErrorCode() {

        var claimed = claim(createNotification(5));

        assertThatThrownBy(() ->
                claimed.markFailed(
                        claimToken,
                        "Invalid destination: user@example.com",
                        NOW.plusSeconds(1)
                )
        ).isInstanceOf(NotificationDomainException.class);
    }

    @Test
    void shouldNotExposeEncryptedPayloadInToString() {

        var notification = createNotification(5);

        assertThat(notification.toString())
                .doesNotContain(
                        notification.payload().ciphertext(),
                        notification.idempotencyKey()
                );
    }

    private NotificationOutbox claim(
            NotificationOutbox notification
    ) {

        return notification.claim(
                claimToken,
                LEASE,
                NOW
        );
    }

    private NotificationOutbox createNotification(
            int maxAttempts
    ) {

        return NotificationOutbox.create(
                UUID.randomUUID(),
                tenantId,
                NotificationEventType.BOOKING_CONFIRMED,
                NotificationChannel.EMAIL,
                NotificationReference.booking(
                        UUID.randomUUID(),
                        0
                ),
                UUID.randomUUID(),
                UUID.randomUUID().toString(),
                new EncryptedNotificationPayload(
                        "encrypted-test-payload",
                        "v1"
                ),
                maxAttempts,
                NOW,
                NOW.plus(Duration.ofHours(2)),
                NOW
        );
    }
}
