package com.spaflow.notification.application;

import com.spaflow.notification.application.config.NotificationWorkerProperties;
import com.spaflow.notification.application.port.out.*;
import com.spaflow.notification.application.service.NotificationWorker;
import com.spaflow.notification.domain.model.*;
import com.spaflow.shared.application.port.out.DatabaseTimePort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class NotificationWorkerTest {

    private static final Instant NOW =
            Instant.parse("2026-12-07T15:00:00Z");

    private static final Duration LEASE =
            Duration.ofSeconds(60);

    private NotificationDispatchPort dispatch;

    private NotificationEligibilityPort eligibility;

    private NotificationPayloadCryptoPort crypto;

    private NotificationDeliveryPort delivery;

    private DatabaseTimePort databaseTime;

    private NotificationWorker worker;

    private NotificationOutbox claimed;

    private NotificationMessage message;

    @BeforeEach
    void setUp() {

        dispatch = mock(NotificationDispatchPort.class);

        eligibility = mock(NotificationEligibilityPort.class);

        crypto = mock(NotificationPayloadCryptoPort.class);

        delivery = mock(NotificationDeliveryPort.class);

        databaseTime = mock(DatabaseTimePort.class);

        worker = createWorker(true);

        claimed = createClaimedNotification(
                5,
                NOW.plusSeconds(3600)
        );

        message = new NotificationMessage(
                NotificationChannel.EMAIL,
                "cliente@example.com",
                "Agendamento confirmado",
                "Seu agendamento foi confirmado."
        );

        when(databaseTime.now())
                .thenReturn(NOW.plusSeconds(1));

        when(dispatch.findExpiredClaims(1))
                .thenReturn(List.of());

        when(dispatch.claim(1, LEASE))
                .thenReturn(List.of(claimed));

        when(eligibility.isEligible(
                eq(claimed),
                any(Instant.class)
        )).thenReturn(true);

        when(eligibility.isEligible(
                eq(claimed),
                eq(message),
                any(Instant.class)
        )).thenReturn(true);

        when(crypto.decrypt(
                claimed.tenantId(),
                claimed.id(),
                claimed.payload()
        )).thenReturn(message);

        when(dispatch.completeAttempt(
                any(NotificationOutbox.class),
                any(NotificationOutbox.class),
                any(NotificationAttempt.class)
        )).thenReturn(true);
    }

    @Test
    void shouldSendNotificationSuccessfully() {

        worker.runCycle();

        verify(delivery).send(
                claimed.tenantId(),
                claimed.id(),
                message
        );

        NotificationOutbox result =
                completedNotification();

        assertEquals(
                NotificationStatus.SENT,
                result.status()
        );

        assertNull(result.claimToken());

        assertNotNull(result.sentAt());
    }

    @Test
    void shouldRegisterSuccessfulAttempt() {

        worker.runCycle();

        NotificationAttempt attempt =
                completedAttempt();

        assertEquals(
                NotificationAttemptOutcome.SENT,
                attempt.outcome()
        );

        assertEquals(
                claimed.claimToken(),
                attempt.claimToken()
        );

        assertNull(attempt.errorCode());
    }

    @Test
    void shouldCancelIneligibleNotification() {

        when(eligibility.isEligible(
                eq(claimed),
                any(Instant.class)
        )).thenReturn(false);

        worker.runCycle();

        assertEquals(
                NotificationStatus.CANCELLED,
                completedNotification().status()
        );

        verifyNoInteractions(
                crypto,
                delivery
        );
    }

    @Test
    void shouldCancelWhenDestinationIsNoLongerEligible() {

        when(eligibility.isEligible(
                eq(claimed),
                eq(message),
                any(Instant.class)
        )).thenReturn(false);

        worker.runCycle();

        assertEquals(
                NotificationStatus.CANCELLED,
                completedNotification().status()
        );

        assertEquals(
                "NOTIFICATION_NOT_ELIGIBLE",
                completedAttempt().errorCode()
        );

        verifyNoInteractions(delivery);
    }

    @Test
    void shouldRetryDecryptionFailure() {

        when(crypto.decrypt(
                claimed.tenantId(),
                claimed.id(),
                claimed.payload()
        )).thenThrow(
                new IllegalStateException(
                        "Unavailable key"
                )
        );

        worker.runCycle();

        assertEquals(
                NotificationStatus.RETRY,
                completedNotification().status()
        );

        assertEquals(
                "PAYLOAD_DECRYPTION_FAILED",
                completedAttempt().errorCode()
        );

        verifyNoInteractions(delivery);
    }

    @Test
    void shouldRejectPayloadChannelMismatch() {

        when(crypto.decrypt(
                claimed.tenantId(),
                claimed.id(),
                claimed.payload()
        )).thenReturn(
                new NotificationMessage(
                        NotificationChannel.SMS,
                        "+5511999999999",
                        null,
                        "Mensagem"
                )
        );

        worker.runCycle();

        assertEquals(
                NotificationStatus.FAILED,
                completedNotification().status()
        );

        assertEquals(
                "PAYLOAD_CHANNEL_MISMATCH",
                completedAttempt().errorCode()
        );

        verifyNoInteractions(delivery);
    }

    @Test
    void shouldRetryTemporaryProviderFailure() {

        doThrow(
                NotificationDeliveryException
                        .retryableFailure(
                                "EMAIL_TIMEOUT"
                        )
        ).when(delivery).send(
                any(UUID.class),
                any(UUID.class),
                any(NotificationMessage.class)
        );

        worker.runCycle();

        NotificationOutbox result =
                completedNotification();

        assertEquals(
                NotificationStatus.RETRY,
                result.status()
        );

        assertEquals(
                NOW.plusSeconds(31),
                result.nextAttemptAt()
        );

        assertEquals(
                NotificationAttemptOutcome.RETRYABLE_FAILURE,
                completedAttempt().outcome()
        );
    }

    @Test
    void shouldRespectProviderRetryAfter() {

        doThrow(
                NotificationDeliveryException
                        .retryableFailure(
                                "PROVIDER_RATE_LIMITED",
                                Duration.ofMinutes(3)
                        )
        ).when(delivery).send(
                any(UUID.class),
                any(UUID.class),
                any(NotificationMessage.class)
        );

        worker.runCycle();

        assertEquals(
                NOW.plusSeconds(181),
                completedNotification().nextAttemptAt()
        );
    }

    @Test
    void shouldFailWhenRetryExceedsExpiration() {

        doThrow(
                NotificationDeliveryException
                        .retryableFailure(
                                "PROVIDER_RATE_LIMITED",
                                Duration.ofHours(2)
                        )
        ).when(delivery).send(
                any(UUID.class),
                any(UUID.class),
                any(NotificationMessage.class)
        );

        worker.runCycle();

        assertEquals(
                NotificationStatus.FAILED,
                completedNotification().status()
        );

        assertEquals(
                "RETRY_WINDOW_EXHAUSTED",
                completedNotification().lastErrorCode()
        );
    }

    @Test
    void shouldFailPermanentProviderError() {

        doThrow(
                NotificationDeliveryException
                        .permanentFailure(
                                "EMAIL_INVALID_DESTINATION"
                        )
        ).when(delivery).send(
                any(UUID.class),
                any(UUID.class),
                any(NotificationMessage.class)
        );

        worker.runCycle();

        assertEquals(
                NotificationStatus.FAILED,
                completedNotification().status()
        );

        assertEquals(
                NotificationAttemptOutcome.PERMANENT_FAILURE,
                completedAttempt().outcome()
        );
    }

    @Test
    void shouldRetryUnexpectedProviderError() {

        doThrow(
                new IllegalStateException(
                        "Unexpected provider failure"
                )
        ).when(delivery).send(
                any(UUID.class),
                any(UUID.class),
                any(NotificationMessage.class)
        );

        worker.runCycle();

        assertEquals(
                NotificationStatus.RETRY,
                completedNotification().status()
        );

        assertEquals(
                "UNEXPECTED_DELIVERY_FAILURE",
                completedAttempt().errorCode()
        );
    }

    @Test
    void shouldNotSendWhenClaimHasExpired() {

        when(databaseTime.now())
                .thenReturn(NOW.plusSeconds(61));

        worker.runCycle();

        verifyNoInteractions(
                crypto,
                delivery
        );

        verify(dispatch, never())
                .completeAttempt(
                        any(),
                        any(),
                        any()
                );
    }

    @Test
    void shouldNotCompleteAfterLeaseExpiration() {

        doAnswer(invocation -> {

            when(databaseTime.now())
                    .thenReturn(
                            NOW.plusSeconds(61)
                    );

            return null;

        }).when(delivery).send(
                any(UUID.class),
                any(UUID.class),
                any(NotificationMessage.class)
        );

        worker.runCycle();

        verify(delivery).send(
                claimed.tenantId(),
                claimed.id(),
                message
        );

        verify(dispatch, never())
                .completeAttempt(
                        any(),
                        any(),
                        any()
                );
    }

    @Test
    void shouldRecoverExpiredClaim() {

        when(databaseTime.now())
                .thenReturn(NOW.plusSeconds(61));

        when(dispatch.findExpiredClaims(1))
                .thenReturn(List.of(claimed));

        when(dispatch.claim(1, LEASE))
                .thenReturn(List.of());

        when(dispatch.recoverExpiredClaim(
                any(),
                any(),
                any()
        )).thenReturn(true);

        worker.runCycle();

        ArgumentCaptor<NotificationOutbox> captor =
                ArgumentCaptor.forClass(
                        NotificationOutbox.class
                );

        verify(dispatch).recoverExpiredClaim(
                eq(claimed),
                captor.capture(),
                argThat(attempt ->
                        attempt.outcome()
                                == NotificationAttemptOutcome.LEASE_EXPIRED
                )
        );

        assertEquals(
                NotificationStatus.RETRY,
                captor.getValue().status()
        );

        assertNull(
                captor.getValue().claimToken()
        );

        verifyNoInteractions(delivery);
    }

    @Test
    void shouldCancelExpiredPendingNotificationsBeforeClaim() {

        worker.runCycle();

        var order = inOrder(dispatch);

        order.verify(dispatch)
                .findExpiredClaims(1);

        order.verify(dispatch)
                .cancelExpiredNotifications(1);

        order.verify(dispatch)
                .claim(1, LEASE);
    }

    @Test
    void shouldStopWhenThereAreNoNotifications() {

        when(dispatch.claim(1, LEASE))
                .thenReturn(List.of());

        worker.runCycle();

        verifyNoInteractions(
                eligibility,
                crypto,
                delivery
        );
    }

    @Test
    void shouldNotRunWhenWorkerIsDisabled() {

        NotificationWorker disabledWorker =
                createWorker(false);

        disabledWorker.runCycle();

        verifyNoInteractions(
                dispatch,
                eligibility,
                crypto,
                delivery,
                databaseTime
        );
    }

    @Test
    void shouldFailWhenMaximumAttemptsAreReached() {

        NotificationOutbox lastAttempt =
                createClaimedNotification(
                        1,
                        NOW.plusSeconds(3600)
                );

        when(dispatch.claim(1, LEASE))
                .thenReturn(List.of(lastAttempt));

        when(eligibility.isEligible(
                eq(lastAttempt),
                any(Instant.class)
        )).thenReturn(true);

        when(eligibility.isEligible(
                eq(lastAttempt),
                eq(message),
                any(Instant.class)
        )).thenReturn(true);

        when(crypto.decrypt(
                lastAttempt.tenantId(),
                lastAttempt.id(),
                lastAttempt.payload()
        )).thenReturn(message);

        doThrow(
                NotificationDeliveryException
                        .retryableFailure(
                                "EMAIL_TIMEOUT"
                        )
        ).when(delivery).send(
                any(UUID.class),
                any(UUID.class),
                any(NotificationMessage.class)
        );

        worker.runCycle();

        ArgumentCaptor<NotificationOutbox> captor =
                ArgumentCaptor.forClass(
                        NotificationOutbox.class
                );

        verify(dispatch).completeAttempt(
                eq(lastAttempt),
                captor.capture(),
                any(NotificationAttempt.class)
        );

        assertEquals(
                NotificationStatus.FAILED,
                captor.getValue().status()
        );

        assertEquals(
                1,
                captor.getValue().attempts()
        );
    }

    private NotificationWorker createWorker(
            boolean enabled
    ) {

        return new NotificationWorker(
                dispatch,
                eligibility,
                crypto,
                delivery,
                databaseTime,
                new NotificationWorkerProperties(
                        enabled,
                        Duration.ofSeconds(5),
                        LEASE,
                        1
                )
        );
    }

    private NotificationOutbox createClaimedNotification(
            int maxAttempts,
            Instant expiresAt
    ) {

        NotificationOutbox pending =
                NotificationOutbox.create(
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
                        maxAttempts,
                        NOW,
                        expiresAt,
                        NOW
                );

        return pending.claim(
                UUID.randomUUID(),
                LEASE,
                NOW
        );
    }

    private NotificationOutbox completedNotification() {

        ArgumentCaptor<NotificationOutbox> captor =
                ArgumentCaptor.forClass(
                        NotificationOutbox.class
                );

        verify(dispatch).completeAttempt(
                eq(claimed),
                captor.capture(),
                any(NotificationAttempt.class)
        );

        return captor.getValue();
    }

    private NotificationAttempt completedAttempt() {

        ArgumentCaptor<NotificationAttempt> captor =
                ArgumentCaptor.forClass(
                        NotificationAttempt.class
                );

        verify(dispatch).completeAttempt(
                eq(claimed),
                any(NotificationOutbox.class),
                captor.capture()
        );

        return captor.getValue();
    }
}
