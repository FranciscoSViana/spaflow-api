package com.spaflow.identity.application.usecase;

import com.spaflow.identity.application.port.out.CustomerIdentityEmailSenderPort;
import com.spaflow.identity.application.port.out.CustomerIdentityOutboxRepositoryPort;
import com.spaflow.identity.domain.model.CustomerIdentityOutboxMessage;
import com.spaflow.notification.application.port.out.NotificationPayloadCryptoPort;
import com.spaflow.notification.domain.model.EncryptedNotificationPayload;
import com.spaflow.notification.domain.model.NotificationChannel;
import com.spaflow.notification.domain.model.NotificationMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CustomerIdentityOutboxWorkerTest {

    private static final Instant NOW =
            Instant.parse("2026-12-10T12:00:00Z");

    private CustomerIdentityOutboxRepositoryPort outbox;

    private NotificationPayloadCryptoPort crypto;

    private CustomerIdentityEmailSenderPort sender;

    private CustomerIdentityOutboxWorker worker;

    private CustomerIdentityOutboxMessage candidate;

    private NotificationMessage message;

    @BeforeEach
    void setUp() {

        outbox = mock(
                CustomerIdentityOutboxRepositoryPort.class
        );

        crypto = mock(
                NotificationPayloadCryptoPort.class
        );

        sender = mock(
                CustomerIdentityEmailSenderPort.class
        );

        worker = new CustomerIdentityOutboxWorker(
                outbox,
                crypto,
                sender,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );

        candidate = new CustomerIdentityOutboxMessage(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                "encrypted-payload",
                "v1",
                1,
                NOW.plusSeconds(900)
        );

        message = new NotificationMessage(
                NotificationChannel.EMAIL,
                "cliente@spaflow.test",
                "Confirmação",
                "Token de teste"
        );
    }

    @Test
    void shouldReturnZeroWhenOutboxIsEmpty() {

        when(outbox.claim(any(), any()))
                .thenReturn(Optional.empty());

        assertEquals(0, worker.processBatch());

        verify(outbox).cancelUnavailable(NOW);

        verifyNoInteractions(crypto, sender);
    }

    @Test
    void shouldSendAndMarkNotificationAsSent() {

        prepareCandidate();

        when(outbox.markSent(
                candidate.id(),
                candidate.leaseId(),
                NOW
        )).thenReturn(true);

        assertEquals(1, worker.processBatch());

        var ordered = inOrder(sender, outbox);

        ordered.verify(sender).send(
                message.destination(),
                message.subject(),
                message.body()
        );

        ordered.verify(outbox).markSent(
                candidate.id(),
                candidate.leaseId(),
                NOW
        );

        verify(outbox, never()).markFailure(
                any(),
                any(),
                any(),
                any()
        );
    }

    @Test
    void shouldCancelUnavailableNotification() {

        when(outbox.claim(any(), any()))
                .thenReturn(
                        Optional.of(candidate),
                        Optional.empty()
                );

        when(outbox.isDeliverable(
                candidate.id(),
                candidate.leaseId(),
                NOW
        )).thenReturn(false);

        assertEquals(1, worker.processBatch());

        verify(outbox).cancel(
                candidate.id(),
                candidate.leaseId()
        );

        verifyNoInteractions(crypto, sender);
    }

    @Test
    void shouldScheduleRetryAfterSmtpFailure() {

        prepareCandidate();

        doThrow(
                new IllegalStateException("SMTP unavailable")
        ).when(sender).send(
                anyString(),
                anyString(),
                anyString()
        );

        assertEquals(1, worker.processBatch());

        verify(outbox).markFailure(
                candidate.id(),
                candidate.leaseId(),
                NOW,
                NOW.plusSeconds(15)
        );

        verify(outbox, never()).markSent(
                any(),
                any(),
                any()
        );
    }

    @Test
    void shouldNotSendWhenDecryptionFails() {

        prepareCandidate();

        when(crypto.decrypt(
                eq(candidate.userId()),
                eq(candidate.id()),
                any(EncryptedNotificationPayload.class)
        )).thenThrow(
                new IllegalStateException("Invalid ciphertext")
        );

        assertEquals(1, worker.processBatch());

        verifyNoInteractions(sender);

        verify(outbox).markFailure(
                candidate.id(),
                candidate.leaseId(),
                NOW,
                NOW.plusSeconds(15)
        );
    }

    @Test
    void shouldCancelWhenTokenIsRevokedBeforeSending() {

        prepareCandidate();

        when(outbox.isDeliverable(
                candidate.id(),
                candidate.leaseId(),
                NOW
        )).thenReturn(true, false);

        assertEquals(1, worker.processBatch());

        verify(outbox).cancel(
                candidate.id(),
                candidate.leaseId()
        );

        verifyNoInteractions(sender);
    }

    @Test
    void shouldLimitBatchToTwentyMessages() {

        when(outbox.claim(any(), any()))
                .thenReturn(Optional.of(candidate));

        when(outbox.isDeliverable(
                candidate.id(),
                candidate.leaseId(),
                NOW
        )).thenReturn(false);

        assertEquals(20, worker.processBatch());

        verify(outbox, times(20))
                .claim(any(), any());

        verifyNoInteractions(sender);
    }

    private void prepareCandidate() {

        when(outbox.claim(any(), any()))
                .thenReturn(
                        Optional.of(candidate),
                        Optional.empty()
                );

        when(outbox.isDeliverable(
                candidate.id(),
                candidate.leaseId(),
                NOW
        )).thenReturn(true);

        when(crypto.decrypt(
                eq(candidate.userId()),
                eq(candidate.id()),
                any(EncryptedNotificationPayload.class)
        )).thenReturn(message);
    }
}
