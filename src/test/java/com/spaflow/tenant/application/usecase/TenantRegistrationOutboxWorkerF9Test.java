package com.spaflow.tenant.application.usecase;

import com.spaflow.identity.application.port.out.CustomerIdentityEmailSenderPort;
import com.spaflow.notification.application.port.out.NotificationPayloadCryptoPort;
import com.spaflow.notification.domain.model.EncryptedNotificationPayload;
import com.spaflow.notification.domain.model.NotificationChannel;
import com.spaflow.notification.domain.model.NotificationMessage;
import com.spaflow.tenant.application.port.out.TenantRegistrationOutboxPort;
import com.spaflow.tenant.application.port.out.TenantRegistrationOutboxPort.ClaimedMessage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

class TenantRegistrationOutboxWorkerF9Test {

    private final TenantRegistrationOutboxPort outbox =
            mock(TenantRegistrationOutboxPort.class);

    private final NotificationPayloadCryptoPort crypto =
            mock(NotificationPayloadCryptoPort.class);

    private final CustomerIdentityEmailSenderPort sender =
            mock(CustomerIdentityEmailSenderPort.class);

    private final TenantRegistrationOutboxWorker worker =
            new TenantRegistrationOutboxWorker(
                    outbox,
                    crypto,
                    sender
            );

    private final UUID messageId =
            UUID.randomUUID();

    private final UUID registrationId =
            UUID.randomUUID();

    private final UUID leaseId =
            UUID.randomUUID();

    private final EncryptedNotificationPayload payload =
            new EncryptedNotificationPayload(
                    "encrypted-test-payload",
                    "v1"
            );

    private final NotificationMessage email =
            new NotificationMessage(
                    NotificationChannel.EMAIL,
                    "owner@example.com",
                    "Confirme seu cadastro",
                    "Confirme seu e-mail no SpaFlow."
            );

    @Test
    void shouldReturnZeroWhenOutboxIsEmpty() {

        when(outbox.claim())
                .thenReturn(Optional.empty());

        assertEquals(0, worker.processBatch());

        var ordered = inOrder(outbox);

        ordered.verify(outbox).cleanupUnavailable();
        ordered.verify(outbox).claim();

        verifyNoInteractions(crypto, sender);
    }

    @Test
    void shouldCancelUnavailableMessageBeforeDecryption() {

        prepareCandidate(1);

        when(outbox.isDeliverable(messageId, leaseId))
                .thenReturn(false);

        assertEquals(1, worker.processBatch());

        verify(outbox).cancel(
                messageId,
                leaseId
        );

        verifyNoInteractions(crypto, sender);

        verify(outbox, never())
                .markSent(any(), any());
    }

    @Test
    void shouldCancelUnsupportedNotificationChannel() {

        prepareCandidate(1);

        when(outbox.isDeliverable(messageId, leaseId))
                .thenReturn(true);

        var sms = new NotificationMessage(
                NotificationChannel.SMS,
                "+5511987654321",
                null,
                "Mensagem de teste."
        );

        when(crypto.decrypt(
                registrationId,
                messageId,
                payload
        )).thenReturn(sms);

        assertEquals(1, worker.processBatch());

        verify(outbox).cancel(
                messageId,
                leaseId
        );

        verifyNoInteractions(sender);

        verify(outbox, never())
                .markSent(any(), any());
    }

    @Test
    void shouldRecheckDeliverabilityAfterDecryption() {

        prepareCandidate(1);

        when(outbox.isDeliverable(messageId, leaseId))
                .thenReturn(true)
                .thenReturn(false);

        prepareEmail();

        assertEquals(1, worker.processBatch());

        verify(outbox, times(2))
                .isDeliverable(messageId, leaseId);

        verify(outbox)
                .cancel(messageId, leaseId);

        verifyNoInteractions(sender);

        verify(outbox, never())
                .markSent(any(), any());
    }

    @Test
    void shouldSendEmailAndMarkMessageAsSent() {

        prepareCandidate(1);

        when(outbox.isDeliverable(messageId, leaseId))
                .thenReturn(true);

        prepareEmail();

        when(outbox.markSent(messageId, leaseId))
                .thenReturn(true);

        assertEquals(1, worker.processBatch());

        var ordered = inOrder(outbox, crypto, sender);

        ordered.verify(outbox)
                .isDeliverable(messageId, leaseId);

        ordered.verify(crypto)
                .decrypt(
                        registrationId,
                        messageId,
                        payload
                );

        ordered.verify(outbox)
                .isDeliverable(messageId, leaseId);

        ordered.verify(sender).send(
                email.destination(),
                email.subject(),
                email.body()
        );

        ordered.verify(outbox)
                .markSent(messageId, leaseId);

        verify(outbox, never())
                .cancel(any(), any());

        verify(outbox, never())
                .markFailure(any(), any(), anyInt());
    }

    @Test
    void shouldHandleLostLeaseAfterEmailDelivery() {

        prepareCandidate(1);

        when(outbox.isDeliverable(messageId, leaseId))
                .thenReturn(true);

        prepareEmail();

        when(outbox.markSent(messageId, leaseId))
                .thenReturn(false);

        assertEquals(1, worker.processBatch());

        verify(sender, times(1)).send(
                email.destination(),
                email.subject(),
                email.body()
        );

        verify(outbox, times(1))
                .markSent(messageId, leaseId);

        verify(outbox, never())
                .markFailure(any(), any(), anyInt());

        verify(outbox, never())
                .cancel(any(), any());
    }

    @ParameterizedTest
    @CsvSource({
            "1,15",
            "2,30",
            "3,60",
            "4,120",
            "5,240",
            "6,300",
            "7,300"
    })
    void shouldApplyExponentialBackoffOnDeliveryFailure(
            int attempts,
            int expectedDelay
    ) {

        prepareCandidate(attempts);

        when(outbox.isDeliverable(messageId, leaseId))
                .thenReturn(true);

        prepareEmail();

        doThrow(new IllegalStateException("Test SMTP failure"))
                .when(sender)
                .send(
                        email.destination(),
                        email.subject(),
                        email.body()
                );

        assertEquals(1, worker.processBatch());

        verify(outbox).markFailure(
                messageId,
                leaseId,
                expectedDelay
        );

        verify(outbox, never())
                .markSent(any(), any());
    }

    @Test
    void shouldMarkFailureWhenDecryptionFails() {

        prepareCandidate(1);

        when(outbox.isDeliverable(messageId, leaseId))
                .thenReturn(true);

        when(crypto.decrypt(
                registrationId,
                messageId,
                payload
        )).thenThrow(
                new IllegalStateException("Test crypto failure")
        );

        assertEquals(1, worker.processBatch());

        verify(outbox).markFailure(
                messageId,
                leaseId,
                15
        );

        verifyNoInteractions(sender);

        verify(outbox, never())
                .markSent(any(), any());
    }

    @Test
    void shouldContinueProcessingAfterMessageFailure() {

        UUID secondMessageId = UUID.randomUUID();
        UUID secondRegistrationId = UUID.randomUUID();
        UUID secondLeaseId = UUID.randomUUID();

        var first = new ClaimedMessage(
                messageId,
                registrationId,
                leaseId,
                1,
                payload
        );

        var second = new ClaimedMessage(
                secondMessageId,
                secondRegistrationId,
                secondLeaseId,
                1,
                payload
        );

        when(outbox.claim())
                .thenReturn(Optional.of(first))
                .thenReturn(Optional.of(second))
                .thenReturn(Optional.empty());

        when(outbox.isDeliverable(any(), any()))
                .thenReturn(true);

        when(crypto.decrypt(
                registrationId,
                messageId,
                payload
        )).thenThrow(
                new IllegalStateException("Test crypto failure")
        );

        when(crypto.decrypt(
                secondRegistrationId,
                secondMessageId,
                payload
        )).thenReturn(email);

        when(outbox.markSent(
                secondMessageId,
                secondLeaseId
        )).thenReturn(true);

        assertEquals(2, worker.processBatch());

        verify(outbox).markFailure(
                messageId,
                leaseId,
                15
        );

        verify(outbox).markSent(
                secondMessageId,
                secondLeaseId
        );

        verify(sender, times(1)).send(
                email.destination(),
                email.subject(),
                email.body()
        );
    }

    @Test
    void shouldLimitProcessingToTwentyMessagesPerBatch() {

        when(outbox.claim())
                .thenAnswer(invocation ->
                        Optional.of(
                                new ClaimedMessage(
                                        UUID.randomUUID(),
                                        UUID.randomUUID(),
                                        UUID.randomUUID(),
                                        1,
                                        payload
                                )
                        )
                );

        when(outbox.isDeliverable(any(), any()))
                .thenReturn(true);

        when(crypto.decrypt(
                any(UUID.class),
                any(UUID.class),
                eq(payload)
        )).thenReturn(email);

        when(outbox.markSent(any(), any()))
                .thenReturn(true);

        assertEquals(20, worker.processBatch());

        verify(outbox, times(1))
                .cleanupUnavailable();

        verify(outbox, times(20))
                .claim();

        verify(outbox, times(40))
                .isDeliverable(any(), any());

        verify(outbox, times(20))
                .markSent(any(), any());

        verify(sender, times(20)).send(
                email.destination(),
                email.subject(),
                email.body()
        );
    }

    private void prepareCandidate(int attempts) {

        var candidate = new ClaimedMessage(
                messageId,
                registrationId,
                leaseId,
                attempts,
                payload
        );

        when(outbox.claim())
                .thenReturn(Optional.of(candidate))
                .thenReturn(Optional.empty());
    }

    private void prepareEmail() {

        when(crypto.decrypt(
                registrationId,
                messageId,
                payload
        )).thenReturn(email);
    }
}
