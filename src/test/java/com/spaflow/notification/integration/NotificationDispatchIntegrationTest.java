package com.spaflow.notification.integration;

import com.spaflow.notification.application.port.in.NotificationEnqueueUseCase;
import com.spaflow.notification.application.port.out.NotificationDispatchPort;
import com.spaflow.notification.domain.model.NotificationAttempt;
import com.spaflow.notification.domain.model.NotificationAttemptOutcome;
import com.spaflow.notification.domain.model.NotificationOutbox;
import com.spaflow.notification.domain.model.NotificationStatus;
import com.spaflow.notification.support.NotificationIntegrationTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NotificationDispatchIntegrationTest
        extends NotificationIntegrationTestSupport {

    private static final Duration LEASE =
            Duration.ofSeconds(60);

    @Autowired
    private NotificationDispatchPort dispatch;

    @Test
    void shouldClaimPendingNotification()
            throws Exception {

        DispatchFixture fixture = createNotification();

        NotificationOutbox claimed = claim(fixture);

        assertThat(claimed.status())
                .isEqualTo(NotificationStatus.PROCESSING);

        assertThat(claimed.attempts())
                .isEqualTo(1);

        assertThat(claimed.claimToken())
                .isNotNull();

        assertThat(claimed.lockedUntil())
                .isEqualTo(claimed.updatedAt().plus(LEASE));

        assertThat(claimed.finishedAt()).isNull();

        assertThat(countAttempts(fixture)).isZero();

        assertThat(load(fixture))
                .usingRecursiveComparison()
                .isEqualTo(claimed);
    }

    @Test
    void shouldNotClaimNotificationScheduledForFuture()
            throws Exception {

        DispatchFixture fixture =
                createNotification(databaseNow().plusSeconds(3600));

        assertThat(dispatch.claim(100, LEASE))
                .noneMatch(item ->
                        item.id().equals(fixture.notificationId())
                );

        assertThat(load(fixture).status())
                .isEqualTo(NotificationStatus.PENDING);

        assertThat(load(fixture).attempts()).isZero();
    }

    @Test
    void shouldNotClaimAlreadyProcessingNotification()
            throws Exception {

        DispatchFixture fixture = createNotification();

        NotificationOutbox original = claim(fixture);

        assertThat(dispatch.claim(100, LEASE))
                .noneMatch(item ->
                        item.id().equals(fixture.notificationId())
                );

        assertThat(load(fixture).claimToken())
                .isEqualTo(original.claimToken());

        assertThat(load(fixture).attempts())
                .isEqualTo(1);
    }

    @Test
    void shouldClaimNotificationOnlyOnceAcrossConcurrentWorkers()
            throws Exception {

        DispatchFixture fixture = createNotification();

        var executor = Executors.newFixedThreadPool(2);

        CountDownLatch ready = new CountDownLatch(2);

        CountDownLatch start = new CountDownLatch(1);

        try {

            var first = executor.submit(() -> {

                ready.countDown();

                if (!start.await(10, TimeUnit.SECONDS)) {

                    throw new IllegalStateException(
                            "Timeout aguardando claim"
                    );
                }

                return dispatch.claim(100, LEASE);
            });

            var second = executor.submit(() -> {

                ready.countDown();

                if (!start.await(10, TimeUnit.SECONDS)) {

                    throw new IllegalStateException(
                            "Timeout aguardando claim"
                    );
                }

                return dispatch.claim(100, LEASE);
            });

            assertThat(
                    ready.await(10, TimeUnit.SECONDS)
            ).isTrue();

            start.countDown();

            var firstResult =
                    first.get(30, TimeUnit.SECONDS);

            var secondResult =
                    second.get(30, TimeUnit.SECONDS);

            long occurrences = java.util.stream.Stream
                    .concat(
                            firstResult.stream(),
                            secondResult.stream()
                    )
                    .filter(item ->
                            item.id().equals(
                                    fixture.notificationId()
                            )
                    )
                    .count();

            assertThat(occurrences).isEqualTo(1L);

            assertThat(load(fixture).attempts())
                    .isEqualTo(1);

        } finally {

            start.countDown();

            executor.shutdownNow();

            assertThat(executor.awaitTermination(
                    10,
                    TimeUnit.SECONDS
            )).isTrue();
        }
    }

    @Test
    void shouldSkipRowLockedByAnotherTransaction()
            throws Exception {

        DispatchFixture fixture = createNotification();

        var executor = Executors.newSingleThreadExecutor();

        CountDownLatch locked = new CountDownLatch(1);

        CountDownLatch release = new CountDownLatch(1);

        try {

            var lockHolder = executor.submit(() -> {

                transactions.executeWithoutResult(status -> {

                    jdbc.queryForObject(
                            """
                                    SELECT id
                                    FROM notification_outbox
                                    WHERE tenant_id = ?
                                      AND id = ?
                                    FOR UPDATE
                                    """,
                            UUID.class,
                            fixture.tenantId(),
                            fixture.notificationId()
                    );

                    locked.countDown();

                    awaitLatch(release);
                });
            });

            assertThat(
                    locked.await(10, TimeUnit.SECONDS)
            ).isTrue();

            try {

                transactions.executeWithoutResult(status -> {

                    jdbc.execute(
                            "SET LOCAL lock_timeout = '2s'"
                    );

                    assertThat(dispatch.claim(100, LEASE))
                            .noneMatch(item ->
                                    item.id().equals(
                                            fixture.notificationId()
                                    )
                            );
                });

            } finally {

                release.countDown();
            }

            lockHolder.get(15, TimeUnit.SECONDS);

            assertThat(claim(fixture).status())
                    .isEqualTo(NotificationStatus.PROCESSING);

        } finally {

            release.countDown();

            executor.shutdownNow();

            assertThat(executor.awaitTermination(
                    10,
                    TimeUnit.SECONDS
            )).isTrue();
        }
    }

    @Test
    void shouldPersistSuccessfulAttemptAtomically()
            throws Exception {

        DispatchFixture fixture = createNotification();

        NotificationOutbox claimed = claim(fixture);

        Instant now = databaseNow();

        NotificationOutbox completed = claimed.markSent(
                claimed.claimToken(),
                now
        );

        NotificationAttempt attempt =
                NotificationAttempt.create(
                        claimed,
                        NotificationAttemptOutcome.SENT,
                        null,
                        now
                );

        assertThat(dispatch.completeAttempt(
                claimed,
                completed,
                attempt
        )).isTrue();

        var persisted = load(fixture);

        assertThat(persisted.status())
                .isEqualTo(NotificationStatus.SENT);

        assertThat(persisted.sentAt())
                .isEqualTo(persisted.finishedAt());

        assertThat(persisted.claimToken()).isNull();

        assertThat(persisted.lockedUntil()).isNull();

        assertThat(countAttempts(fixture)).isEqualTo(1L);

        assertThat(dispatch.completeAttempt(
                claimed,
                completed,
                attempt
        )).isFalse();

        assertThat(countAttempts(fixture)).isEqualTo(1L);
    }

    @Test
    void shouldPersistRetryableFailure()
            throws Exception {

        DispatchFixture fixture = createNotification();

        NotificationOutbox claimed = claim(fixture);

        Instant now = databaseNow();

        Instant retryAt = now.plusSeconds(300);

        NotificationOutbox retry = claimed.scheduleRetry(
                claimed.claimToken(),
                retryAt,
                "PROVIDER_UNAVAILABLE",
                now
        );

        NotificationAttempt attempt =
                NotificationAttempt.create(
                        claimed,
                        NotificationAttemptOutcome.RETRYABLE_FAILURE,
                        "PROVIDER_UNAVAILABLE",
                        now
                );

        assertThat(dispatch.completeAttempt(
                claimed,
                retry,
                attempt
        )).isTrue();

        var persisted = load(fixture);

        assertThat(persisted.status())
                .isEqualTo(NotificationStatus.RETRY);

        assertThat(persisted.nextAttemptAt())
                .isEqualTo(retryAt);

        assertThat(persisted.lastErrorCode())
                .isEqualTo("PROVIDER_UNAVAILABLE");

        assertThat(persisted.claimToken()).isNull();

        assertThat(persisted.finishedAt()).isNull();

        assertThat(countAttempts(fixture)).isEqualTo(1L);

        assertThat(dispatch.claim(100, LEASE))
                .noneMatch(item ->
                        item.id().equals(fixture.notificationId())
                );
    }

    @Test
    void shouldPersistPermanentFailure()
            throws Exception {

        DispatchFixture fixture = createNotification();

        NotificationOutbox claimed = claim(fixture);

        Instant now = databaseNow();

        NotificationOutbox failed = claimed.markFailed(
                claimed.claimToken(),
                "INVALID_DESTINATION",
                now
        );

        NotificationAttempt attempt =
                NotificationAttempt.create(
                        claimed,
                        NotificationAttemptOutcome.PERMANENT_FAILURE,
                        "INVALID_DESTINATION",
                        now
                );

        assertThat(dispatch.completeAttempt(
                claimed,
                failed,
                attempt
        )).isTrue();

        var persisted = load(fixture);

        assertThat(persisted.status())
                .isEqualTo(NotificationStatus.FAILED);

        assertThat(persisted.finishedAt()).isNotNull();

        assertThat(persisted.sentAt()).isNull();

        assertThat(persisted.claimToken()).isNull();

        assertThat(countAttempts(fixture)).isEqualTo(1L);
    }

    @Test
    void shouldRecoverExpiredClaimOnlyOnce()
            throws Exception {

        DispatchFixture fixture = createNotification();

        claim(fixture);

        expireLease(fixture);

        NotificationOutbox expired = load(fixture);

        assertThat(dispatch.findExpiredClaims(100))
                .anyMatch(item ->
                        item.id().equals(fixture.notificationId())
                );

        Instant now = databaseNow();

        NotificationOutbox recovered =
                expired.recoverExpiredClaim(
                        now.plusSeconds(300),
                        now
                );

        NotificationAttempt attempt =
                NotificationAttempt.create(
                        expired,
                        NotificationAttemptOutcome.LEASE_EXPIRED,
                        "LEASE_EXPIRED",
                        now
                );

        assertThat(dispatch.recoverExpiredClaim(
                expired,
                recovered,
                attempt
        )).isTrue();

        assertThat(dispatch.recoverExpiredClaim(
                expired,
                recovered,
                attempt
        )).isFalse();

        var persisted = load(fixture);

        assertThat(persisted.status())
                .isEqualTo(NotificationStatus.RETRY);

        assertThat(persisted.lastErrorCode())
                .isEqualTo("LEASE_EXPIRED");

        assertThat(persisted.claimToken()).isNull();

        assertThat(persisted.lockedUntil()).isNull();

        assertThat(countAttempts(fixture)).isEqualTo(1L);
    }

    @Test
    void shouldRejectCompletionAfterLeaseExpires()
            throws Exception {

        DispatchFixture fixture = createNotification();

        NotificationOutbox claimed = claim(fixture);

        Instant now = databaseNow();

        NotificationOutbox completed = claimed.markSent(
                claimed.claimToken(),
                now
        );

        NotificationAttempt attempt =
                NotificationAttempt.create(
                        claimed,
                        NotificationAttemptOutcome.SENT,
                        null,
                        now
                );

        expireLease(fixture);

        assertThat(dispatch.completeAttempt(
                claimed,
                completed,
                attempt
        )).isFalse();

        assertThat(load(fixture).status())
                .isEqualTo(NotificationStatus.PROCESSING);

        assertThat(countAttempts(fixture)).isZero();
    }

    @Test
    void shouldRollbackCompletionWhenAttemptPersistenceFails()
            throws Exception {

        DispatchFixture fixture = createNotification();

        NotificationOutbox claimed = claim(fixture);

        Instant now = databaseNow();

        NotificationOutbox completed = claimed.markSent(
                claimed.claimToken(),
                now
        );

        NotificationAttempt attempt =
                NotificationAttempt.create(
                        claimed,
                        NotificationAttemptOutcome.SENT,
                        null,
                        now
                );

        String constraint =
                "test_attempt_failure_"
                        + UUID.randomUUID()
                        .toString()
                        .replace("-", "");

        jdbc.execute(
                """
                        ALTER TABLE notification_attempts
                        ADD CONSTRAINT %s
                        CHECK (tenant_id <> '%s'::uuid)
                        NOT VALID
                        """.formatted(
                        constraint,
                        fixture.tenantId()
                )
        );

        try {

            assertThatThrownBy(() ->
                    dispatch.completeAttempt(
                            claimed,
                            completed,
                            attempt
                    )
            )
                    .isInstanceOf(
                            DataIntegrityViolationException.class
                    )
                    .hasStackTraceContaining(constraint);

            assertThat(load(fixture).status())
                    .isEqualTo(NotificationStatus.PROCESSING);

            assertThat(load(fixture).claimToken())
                    .isEqualTo(claimed.claimToken());

            assertThat(countAttempts(fixture)).isZero();

        } finally {

            jdbc.execute(
                    """
                            ALTER TABLE notification_attempts
                            DROP CONSTRAINT IF EXISTS %s
                            """.formatted(constraint)
            );
        }

        assertThat(dispatch.completeAttempt(
                claimed,
                completed,
                attempt
        )).isTrue();

        assertThat(load(fixture).status())
                .isEqualTo(NotificationStatus.SENT);

        assertThat(countAttempts(fixture)).isEqualTo(1L);
    }

    @Test
    void shouldNotCancelNotificationUsingAnotherTenant()
            throws Exception {

        DispatchFixture fixture = createNotification();

        Fixture otherTenant = createFixture();

        assertThat(dispatch.cancelPending(
                otherTenant.tenantId(),
                fixture.notificationId(),
                "TEST_CANCELLED",
                databaseNow()
        )).isFalse();

        assertThat(load(fixture).status())
                .isEqualTo(NotificationStatus.PENDING);

        assertThat(dispatch.cancelPending(
                fixture.tenantId(),
                fixture.notificationId(),
                "TEST_CANCELLED",
                databaseNow()
        )).isTrue();

        assertThat(load(fixture).status())
                .isEqualTo(NotificationStatus.CANCELLED);

        assertThat(countAttempts(fixture)).isZero();
    }

    private DispatchFixture createNotification()
            throws Exception {

        return createNotification(null);
    }

    private DispatchFixture createNotification(
            Instant scheduledAt
    ) throws Exception {

        Fixture fixture = createFixture();

        var booking = createPublicBooking(fixture);

        configureNotifications(
                fixture.tenantId(),
                CONFIRMED,
                EMAIL
        );

        var command = createNotificationCommand(
                fixture.tenantId(),
                booking.bookingId(),
                0L,
                CONFIRMED,
                scheduledAt,
                fixture.start()
        );

        var result = enqueueNotification(command);

        assertThat(result.outcome())
                .isEqualTo(
                        NotificationEnqueueUseCase
                                .Outcome.ENQUEUED
                );

        return new DispatchFixture(
                fixture.tenantId(),
                result.notificationId()
        );
    }

    private NotificationOutbox claim(
            DispatchFixture fixture
    ) {

        List<NotificationOutbox> result =
                dispatch.claim(100, LEASE);

        return result.stream()
                .filter(item ->
                        item.id().equals(
                                fixture.notificationId()
                        )
                )
                .findFirst()
                .orElseThrow(() ->
                        new AssertionError(
                                "Notificação não adquirida: "
                                        + fixture.notificationId()
                        )
                );
    }

    private NotificationOutbox load(
            DispatchFixture fixture
    ) {

        return outbox.findById(
                fixture.tenantId(),
                fixture.notificationId()
        ).orElseThrow();
    }

    private void expireLease(
            DispatchFixture fixture
    ) {

        int affected = jdbc.update(
                """
                        UPDATE notification_outbox
                        SET locked_until = updated_at
                                           + INTERVAL '1 microsecond'
                        WHERE tenant_id = ?
                          AND id = ?
                          AND status = 'PROCESSING'
                        """,
                fixture.tenantId(),
                fixture.notificationId()
        );

        assertThat(affected).isEqualTo(1);

        assertThat(load(fixture).lockedUntil())
                .isBeforeOrEqualTo(databaseNow());
    }

    private long countAttempts(
            DispatchFixture fixture
    ) {

        Long count = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM notification_attempts
                        WHERE tenant_id = ?
                          AND notification_id = ?
                        """,
                Long.class,
                fixture.tenantId(),
                fixture.notificationId()
        );

        return count == null ? 0L : count;
    }

    private void awaitLatch(CountDownLatch latch) {

        try {

            if (!latch.await(15, TimeUnit.SECONDS)) {

                throw new IllegalStateException(
                        "Timeout aguardando liberação do lock"
                );
            }

        } catch (InterruptedException exception) {

            Thread.currentThread().interrupt();

            throw new IllegalStateException(
                    "Thread interrompida",
                    exception
            );
        }
    }

    private record DispatchFixture(
            UUID tenantId,
            UUID notificationId
    ) {
    }
}
