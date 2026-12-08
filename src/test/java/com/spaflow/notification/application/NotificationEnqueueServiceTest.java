package com.spaflow.notification.application;

import com.spaflow.notification.application.port.in.NotificationEnqueueUseCase.EnqueueCommand;
import com.spaflow.notification.application.port.in.NotificationEnqueueUseCase.Outcome;
import com.spaflow.notification.application.port.out.*;
import com.spaflow.notification.application.usecase.NotificationEnqueueService;
import com.spaflow.notification.domain.exception.NotificationDomainException;
import com.spaflow.notification.domain.model.*;
import com.spaflow.notification.domain.service.NotificationIdempotencyKeyFactory;
import com.spaflow.shared.application.port.out.DatabaseTimePort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class NotificationEnqueueServiceTest {

    private static final Instant NOW =
            Instant.parse("2026-12-07T12:00:00Z");

    private static final NotificationEventType EVENT =
            NotificationEventType.BOOKING_CONFIRMED;

    private static final NotificationChannel CHANNEL =
            NotificationChannel.EMAIL;

    private final UUID tenantId =
            UUID.randomUUID();

    private final NotificationReference reference =
            NotificationReference.booking(
                    UUID.randomUUID(),
                    0
            );

    private NotificationPreferenceRepositoryPort preferences;

    private NotificationTemplateRepositoryPort templates;

    private NotificationOutboxRepositoryPort outbox;

    private NotificationPayloadCryptoPort crypto;

    private NotificationTemplateLockPort lock;

    private DatabaseTimePort databaseTime;

    private NotificationEnqueueService service;

    private NotificationTemplate template;

    private EncryptedNotificationPayload encrypted;

    @BeforeEach
    void setUp() {

        preferences = mock(
                NotificationPreferenceRepositoryPort.class
        );

        templates = mock(
                NotificationTemplateRepositoryPort.class
        );

        outbox = mock(
                NotificationOutboxRepositoryPort.class
        );

        crypto = mock(
                NotificationPayloadCryptoPort.class
        );

        lock = mock(
                NotificationTemplateLockPort.class
        );

        databaseTime = mock(
                DatabaseTimePort.class
        );

        service = new NotificationEnqueueService(
                preferences,
                templates,
                outbox,
                crypto,
                lock,
                databaseTime
        );

        template = NotificationTemplate.create(
                tenantId,
                EVENT,
                CHANNEL,
                1,
                "Confirmação",
                "Olá, {{customerName}}",
                NOW
        ).activate(NOW);

        encrypted = new EncryptedNotificationPayload(
                "Y2lwaGVydGV4dA==",
                "v1"
        );

        when(databaseTime.now())
                .thenReturn(NOW);

        when(outbox.findByIdempotencyKey(
                eq(tenantId),
                eq(EVENT),
                eq(CHANNEL),
                anyString()
        )).thenReturn(Optional.empty());
    }

    @Test
    void shouldEnqueueEncryptedNotification() {

        enableConfiguration();

        when(outbox.insertIfAbsent(any()))
                .thenReturn(true);

        var result = service.enqueue(
                command(
                        "cliente@example.com",
                        NOW,
                        NOW.plusSeconds(3600)
                )
        );

        assertEquals(
                Outcome.ENQUEUED,
                result.outcome()
        );

        assertNotNull(result.notificationId());

        ArgumentCaptor<NotificationOutbox> captor =
                ArgumentCaptor.forClass(
                        NotificationOutbox.class
                );

        verify(outbox).insertIfAbsent(
                captor.capture()
        );

        NotificationOutbox saved =
                captor.getValue();

        assertEquals(
                result.notificationId(),
                saved.id()
        );

        assertEquals(
                tenantId,
                saved.tenantId()
        );

        assertEquals(
                NotificationStatus.PENDING,
                saved.status()
        );

        assertEquals(
                template.id(),
                saved.templateId()
        );

        assertEquals(
                encrypted,
                saved.payload()
        );

        assertEquals(
                0,
                saved.attempts()
        );

        assertEquals(
                5,
                saved.maxAttempts()
        );

        verify(crypto).encrypt(
                eq(tenantId),
                eq(saved.id()),
                eq(
                        new NotificationMessage(
                                CHANNEL,
                                "cliente@example.com",
                                "Confirmação",
                                "Olá, Maria"
                        )
                )
        );
    }

    @Test
    void shouldSkipMissingPreference() {

        when(preferences.findByEventAndChannel(
                tenantId,
                EVENT,
                CHANNEL
        )).thenReturn(Optional.empty());

        var result = service.enqueue(
                validCommand()
        );

        assertEquals(
                Outcome.DISABLED,
                result.outcome()
        );

        assertNull(result.notificationId());

        verifyNoInteractions(crypto);

        verify(outbox, never())
                .insertIfAbsent(any());
    }

    @Test
    void shouldSkipDisabledPreference() {

        when(preferences.findByEventAndChannel(
                tenantId,
                EVENT,
                CHANNEL
        )).thenReturn(
                Optional.of(
                        NotificationPreference.create(
                                tenantId,
                                EVENT,
                                CHANNEL,
                                false,
                                null,
                                NOW
                        )
                )
        );

        var result = service.enqueue(
                validCommand()
        );

        assertEquals(
                Outcome.DISABLED,
                result.outcome()
        );

        verifyNoInteractions(crypto);
    }

    @Test
    void shouldSkipMissingTemplate() {

        enablePreference();

        when(templates.findActive(
                tenantId,
                EVENT,
                CHANNEL
        )).thenReturn(Optional.empty());

        var result = service.enqueue(
                validCommand()
        );

        assertEquals(
                Outcome.TEMPLATE_NOT_CONFIGURED,
                result.outcome()
        );

        verifyNoInteractions(crypto);
    }

    @Test
    void shouldSkipMissingDestination() {

        enablePreference();

        var result = service.enqueue(
                command(
                        null,
                        NOW,
                        NOW.plusSeconds(3600)
                )
        );

        assertEquals(
                Outcome.DESTINATION_UNAVAILABLE,
                result.outcome()
        );

        verifyNoInteractions(crypto);
    }

    @Test
    void shouldSkipExpiredNotification() {

        enablePreference();

        var result = service.enqueue(
                command(
                        "cliente@example.com",
                        NOW,
                        NOW
                )
        );

        assertEquals(
                Outcome.EXPIRED,
                result.outcome()
        );

        verifyNoInteractions(crypto);
    }

    @Test
    void shouldReplayExistingNotification() {

        NotificationOutbox existing =
                existingNotification();

        when(outbox.findByIdempotencyKey(
                tenantId,
                EVENT,
                CHANNEL,
                existing.idempotencyKey()
        )).thenReturn(Optional.of(existing));

        var result = service.enqueue(
                validCommand()
        );

        assertEquals(
                Outcome.ALREADY_ENQUEUED,
                result.outcome()
        );

        assertEquals(
                existing.id(),
                result.notificationId()
        );

        verifyNoInteractions(
                preferences,
                templates,
                crypto
        );

        verify(outbox, never())
                .insertIfAbsent(any());
    }

    @Test
    void shouldRecoverConcurrentInsert() {

        enableConfiguration();

        NotificationOutbox existing =
                existingNotification();

        when(outbox.findByIdempotencyKey(
                tenantId,
                EVENT,
                CHANNEL,
                existing.idempotencyKey()
        ))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(existing));

        when(outbox.insertIfAbsent(any()))
                .thenReturn(false);

        var result = service.enqueue(
                validCommand()
        );

        assertEquals(
                Outcome.ALREADY_ENQUEUED,
                result.outcome()
        );

        assertEquals(
                existing.id(),
                result.notificationId()
        );
    }

    @Test
    void shouldPropagateEncryptionFailure() {

        enableConfiguration();

        when(crypto.encrypt(
                eq(tenantId),
                any(UUID.class),
                any(NotificationMessage.class)
        )).thenThrow(
                new NotificationDomainException(
                        "Encryption unavailable"
                )
        );

        assertThrows(
                NotificationDomainException.class,
                () -> service.enqueue(validCommand())
        );

        verify(outbox, never())
                .insertIfAbsent(any());
    }

    @Test
    void shouldNormalizePastSchedule() {

        enableConfiguration();

        when(outbox.insertIfAbsent(any()))
                .thenReturn(true);

        service.enqueue(
                command(
                        "cliente@example.com",
                        NOW.minusSeconds(60),
                        NOW.plusSeconds(3600)
                )
        );

        ArgumentCaptor<NotificationOutbox> captor =
                ArgumentCaptor.forClass(
                        NotificationOutbox.class
                );

        verify(outbox).insertIfAbsent(
                captor.capture()
        );

        assertEquals(
                NOW,
                captor.getValue().scheduledAt()
        );
    }

    @Test
    void shouldPreserveFutureSchedule() {

        enableConfiguration();

        when(outbox.insertIfAbsent(any()))
                .thenReturn(true);

        Instant future =
                NOW.plusSeconds(1800);

        service.enqueue(
                command(
                        "cliente@example.com",
                        future,
                        NOW.plusSeconds(3600)
                )
        );

        ArgumentCaptor<NotificationOutbox> captor =
                ArgumentCaptor.forClass(
                        NotificationOutbox.class
                );

        verify(outbox).insertIfAbsent(
                captor.capture()
        );

        assertEquals(
                future,
                captor.getValue().scheduledAt()
        );
    }

    @Test
    void shouldAcquireLockBeforeReadingConfiguration() {

        enableConfiguration();

        when(outbox.insertIfAbsent(any()))
                .thenReturn(true);

        service.enqueue(validCommand());

        var order = inOrder(
                lock,
                outbox,
                preferences,
                templates
        );

        order.verify(lock).lock(
                tenantId,
                EVENT,
                CHANNEL
        );

        order.verify(outbox).findByIdempotencyKey(
                eq(tenantId),
                eq(EVENT),
                eq(CHANNEL),
                anyString()
        );

        order.verify(preferences)
                .findByEventAndChannel(
                        tenantId,
                        EVENT,
                        CHANNEL
                );

        order.verify(templates).findActive(
                tenantId,
                EVENT,
                CHANNEL
        );
    }

    @Test
    void shouldRedactCommandContent() {

        var command = validCommand();

        assertFalse(
                command.toString()
                        .contains(command.destination())
        );

        assertFalse(
                command.toString().contains("Maria")
        );
    }

    private void enablePreference() {

        when(preferences.findByEventAndChannel(
                tenantId,
                EVENT,
                CHANNEL
        )).thenReturn(
                Optional.of(
                        NotificationPreference.create(
                                tenantId,
                                EVENT,
                                CHANNEL,
                                true,
                                null,
                                NOW
                        )
                )
        );
    }

    private void enableConfiguration() {

        enablePreference();

        when(templates.findActive(
                tenantId,
                EVENT,
                CHANNEL
        )).thenReturn(Optional.of(template));

        when(crypto.encrypt(
                eq(tenantId),
                any(UUID.class),
                any(NotificationMessage.class)
        )).thenReturn(encrypted);
    }

    private EnqueueCommand validCommand() {

        return command(
                "cliente@example.com",
                NOW,
                NOW.plusSeconds(3600)
        );
    }

    private EnqueueCommand command(
            String destination,
            Instant scheduledAt,
            Instant expiresAt
    ) {

        return new EnqueueCommand(
                tenantId,
                EVENT,
                CHANNEL,
                reference,
                destination,
                Map.of("customerName", "Maria"),
                scheduledAt,
                expiresAt
        );
    }

    private NotificationOutbox existingNotification() {

        String key =
                new NotificationIdempotencyKeyFactory()
                        .create(
                                tenantId,
                                EVENT,
                                CHANNEL,
                                reference
                        );

        return NotificationOutbox.create(
                UUID.randomUUID(),
                tenantId,
                EVENT,
                CHANNEL,
                reference,
                template.id(),
                key,
                encrypted,
                5,
                NOW,
                NOW.plusSeconds(3600),
                NOW
        );
    }
}
