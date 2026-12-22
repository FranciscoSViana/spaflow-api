package com.spaflow.tenant.adapter.in.scheduler;

import com.spaflow.identity.application.port.out.CustomerIdentityEmailSenderPort;
import com.spaflow.notification.application.port.out.NotificationPayloadCryptoPort;
import com.spaflow.notification.domain.model.EncryptedNotificationPayload;
import com.spaflow.notification.domain.model.NotificationChannel;
import com.spaflow.notification.domain.model.NotificationMessage;
import com.spaflow.tenant.application.port.out.TenantRegistrationManagementRepositoryPort;
import com.spaflow.tenant.application.port.out.TenantRegistrationManagementRepositoryPort.Delivery;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.Mockito.*;

class TenantOwnerInvitationSchedulerF9Test {

    private final TenantRegistrationManagementRepositoryPort repository =
            mock(TenantRegistrationManagementRepositoryPort.class);

    private final NotificationPayloadCryptoPort crypto =
            mock(NotificationPayloadCryptoPort.class);

    private final CustomerIdentityEmailSenderPort sender =
            mock(CustomerIdentityEmailSenderPort.class);

    private final TenantOwnerInvitationScheduler scheduler =
            new TenantOwnerInvitationScheduler(
                    repository,
                    crypto,
                    sender
            );

    private final UUID registrationId =
            UUID.randomUUID();

    private final UUID messageId =
            UUID.randomUUID();

    private final UUID leaseId =
            UUID.randomUUID();

    private final EncryptedNotificationPayload payload =
            new EncryptedNotificationPayload(
                    "encrypted-test-payload",
                    "v1"
            );

    private final NotificationMessage message =
            new NotificationMessage(
                    NotificationChannel.EMAIL,
                    "owner@example.com",
                    "Convite SpaFlow",
                    "Ative sua conta."
            );

    @Test
    void shouldCleanupAndStopWhenNoDeliveryExists() {

        when(repository.claimDelivery(any(UUID.class)))
                .thenReturn(Optional.empty());

        scheduler.process();

        var ordered = inOrder(repository);

        ordered.verify(repository)
                .cleanupDeliveries();

        ordered.verify(repository)
                .claimDelivery(any(UUID.class));

        verifyNoInteractions(crypto, sender);

        verify(repository, never())
                .finishDelivery(any(), any(), anyBoolean());
    }

    @Test
    void shouldSendInvitationAndFinishSuccessfully() {

        prepareDelivery();

        when(crypto.decrypt(
                registrationId,
                messageId,
                payload
        )).thenReturn(message);

        scheduler.process();

        var ordered = inOrder(crypto, sender, repository);

        ordered.verify(crypto).decrypt(
                registrationId,
                messageId,
                payload
        );

        ordered.verify(sender).send(
                message.destination(),
                message.subject(),
                message.body()
        );

        ordered.verify(repository).finishDelivery(
                registrationId,
                leaseId,
                true
        );
    }

    @Test
    void shouldRecordFailureWhenDecryptionFails() {

        prepareDelivery();

        when(crypto.decrypt(
                registrationId,
                messageId,
                payload
        )).thenThrow(
                new IllegalStateException("Test crypto failure")
        );

        assertDoesNotThrow(scheduler::process);

        verifyNoInteractions(sender);

        verify(repository).finishDelivery(
                registrationId,
                leaseId,
                false
        );
    }

    @Test
    void shouldRecordFailureWhenEmailDeliveryFails() {

        prepareDelivery();

        when(crypto.decrypt(
                registrationId,
                messageId,
                payload
        )).thenReturn(message);

        doThrow(new IllegalStateException("Test SMTP failure"))
                .when(sender)
                .send(
                        message.destination(),
                        message.subject(),
                        message.body()
                );

        assertDoesNotThrow(scheduler::process);

        verify(repository).finishDelivery(
                registrationId,
                leaseId,
                false
        );

        verify(repository, never()).finishDelivery(
                registrationId,
                leaseId,
                true
        );
    }

    @Test
    void shouldContinueAfterIndividualDeliveryFailure() {

        UUID secondRegistrationId = UUID.randomUUID();
        UUID secondMessageId = UUID.randomUUID();
        UUID secondLeaseId = UUID.randomUUID();

        var first = new Delivery(
                registrationId,
                messageId,
                leaseId,
                payload
        );

        var second = new Delivery(
                secondRegistrationId,
                secondMessageId,
                secondLeaseId,
                payload
        );

        when(repository.claimDelivery(any(UUID.class)))
                .thenReturn(Optional.of(first))
                .thenReturn(Optional.of(second))
                .thenReturn(Optional.empty());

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
        )).thenReturn(message);

        scheduler.process();

        verify(repository).finishDelivery(
                registrationId,
                leaseId,
                false
        );

        verify(repository).finishDelivery(
                secondRegistrationId,
                secondLeaseId,
                true
        );

        verify(sender, times(1)).send(
                message.destination(),
                message.subject(),
                message.body()
        );
    }

    @Test
    void shouldLimitProcessingToTenDeliveriesPerExecution() {

        when(repository.claimDelivery(any(UUID.class)))
                .thenAnswer(invocation ->
                        Optional.of(
                                new Delivery(
                                        UUID.randomUUID(),
                                        UUID.randomUUID(),
                                        invocation.getArgument(0, UUID.class),
                                        payload
                                )
                        )
                );

        when(crypto.decrypt(
                any(UUID.class),
                any(UUID.class),
                eq(payload)
        )).thenReturn(message);

        scheduler.process();

        verify(repository, times(1))
                .cleanupDeliveries();

        verify(repository, times(10))
                .claimDelivery(any(UUID.class));

        verify(repository, times(10))
                .finishDelivery(
                        any(UUID.class),
                        any(UUID.class),
                        eq(true)
                );

        verify(sender, times(10)).send(
                message.destination(),
                message.subject(),
                message.body()
        );
    }

    private void prepareDelivery() {

        var delivery = new Delivery(
                registrationId,
                messageId,
                leaseId,
                payload
        );

        when(repository.claimDelivery(any(UUID.class)))
                .thenReturn(Optional.of(delivery))
                .thenReturn(Optional.empty());
    }
}
