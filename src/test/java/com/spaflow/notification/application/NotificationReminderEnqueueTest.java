package com.spaflow.notification.application;

import com.spaflow.notification.application.port.in.NotificationEnqueueUseCase.EnqueueCommand;
import com.spaflow.notification.application.port.in.NotificationEnqueueUseCase.Outcome;
import com.spaflow.notification.application.port.out.*;
import com.spaflow.notification.application.usecase.NotificationEnqueueService;
import com.spaflow.notification.domain.model.*;
import com.spaflow.shared.application.port.out.DatabaseTimePort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class NotificationReminderEnqueueTest {

    private static final UUID TENANT_ID =
            UUID.randomUUID();

    private static final UUID BOOKING_ID =
            UUID.randomUUID();

    private static final Instant NOW =
            Instant.parse("2026-12-08T15:00:00Z");

    private static final NotificationEventType EVENT =
            NotificationEventType.BOOKING_REMINDER;

    private static final NotificationChannel CHANNEL =
            NotificationChannel.EMAIL;

    private NotificationPreferenceRepositoryPort preferences;

    private NotificationTemplateRepositoryPort templates;

    private NotificationOutboxRepositoryPort outbox;

    private NotificationPayloadCryptoPort crypto;

    private NotificationTemplateLockPort lock;

    private DatabaseTimePort databaseTime;

    private NotificationEnqueueService service;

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

        when(databaseTime.now())
                .thenReturn(NOW);

        when(outbox.findByIdempotencyKey(
                eq(TENANT_ID),
                eq(EVENT),
                eq(CHANNEL),
                anyString()
        )).thenReturn(Optional.empty());

        when(preferences.findByEventAndChannel(
                TENANT_ID,
                EVENT,
                CHANNEL
        )).thenReturn(
                Optional.of(
                        NotificationPreference.create(
                                TENANT_ID,
                                EVENT,
                                CHANNEL,
                                true,
                                1440,
                                NOW.minusSeconds(60)
                        )
                )
        );
    }

    @Test
    void shouldRejectReminderWithoutSchedule() {

        var result = service.enqueue(
                command(null)
        );

        assertEquals(
                Outcome.EXPIRED,
                result.outcome()
        );

        verifyNoInteractions(
                templates,
                crypto
        );

        verify(outbox, never())
                .insertIfAbsent(any());
    }

    @Test
    void shouldRejectReminderScheduledInThePast() {

        var result = service.enqueue(
                command(
                        NOW.minusSeconds(1)
                )
        );

        assertEquals(
                Outcome.EXPIRED,
                result.outcome()
        );

        verifyNoInteractions(
                templates,
                crypto
        );

        verify(outbox, never())
                .insertIfAbsent(any());
    }

    @Test
    void shouldRejectReminderScheduledAtCurrentTime() {

        var result = service.enqueue(
                command(NOW)
        );

        assertEquals(
                Outcome.EXPIRED,
                result.outcome()
        );

        verifyNoInteractions(
                templates,
                crypto
        );

        verify(outbox, never())
                .insertIfAbsent(any());
    }

    @Test
    void shouldPreserveFutureSchedule() {

        prepareTemplateAndCrypto();

        when(outbox.insertIfAbsent(any()))
                .thenReturn(true);

        Instant scheduledAt =
                NOW.plusSeconds(3600);

        var result = service.enqueue(
                command(scheduledAt)
        );

        assertEquals(
                Outcome.ENQUEUED,
                result.outcome()
        );

        verify(outbox).insertIfAbsent(
                argThat(notification ->
                        notification.scheduledAt()
                                .equals(scheduledAt)
                )
        );
    }

    @Test
    void shouldRejectReminderThatBecomesDueDuringEncryption() {

        prepareTemplateAndCrypto();

        Instant scheduledAt =
                NOW.plusSeconds(1);

        when(databaseTime.now())
                .thenReturn(
                        NOW,
                        scheduledAt
                );

        var result = service.enqueue(
                command(scheduledAt)
        );

        assertEquals(
                Outcome.EXPIRED,
                result.outcome()
        );

        verify(crypto).encrypt(
                eq(TENANT_ID),
                any(UUID.class),
                any(NotificationMessage.class)
        );

        verify(outbox, never())
                .insertIfAbsent(any());
    }

    @Test
    void shouldUseLatestDatabaseTimeForCreation() {

        prepareTemplateAndCrypto();

        when(outbox.insertIfAbsent(any()))
                .thenReturn(true);

        Instant latest =
                NOW.plusSeconds(1);

        when(databaseTime.now())
                .thenReturn(
                        NOW,
                        latest
                );

        var result = service.enqueue(
                command(
                        NOW.plusSeconds(3600)
                )
        );

        assertEquals(
                Outcome.ENQUEUED,
                result.outcome()
        );

        verify(outbox).insertIfAbsent(
                argThat(notification ->
                        notification.createdAt()
                                .equals(latest)
                )
        );
    }

    private void prepareTemplateAndCrypto() {

        var template = NotificationTemplate.create(
                TENANT_ID,
                EVENT,
                CHANNEL,
                1,
                "Lembrete de atendimento",
                "Olá, {{customerName}}!",
                NOW.minusSeconds(120)
        ).activate(
                NOW.minusSeconds(60)
        );

        when(templates.findActive(
                TENANT_ID,
                EVENT,
                CHANNEL
        )).thenReturn(
                Optional.of(template)
        );

        when(crypto.encrypt(
                eq(TENANT_ID),
                any(UUID.class),
                any(NotificationMessage.class)
        )).thenReturn(
                new EncryptedNotificationPayload(
                        "encrypted-test-payload",
                        "v1"
                )
        );
    }

    private EnqueueCommand command(
            Instant scheduledAt
    ) {

        return new EnqueueCommand(
                TENANT_ID,
                EVENT,
                CHANNEL,
                NotificationReference.booking(
                        BOOKING_ID,
                        1L
                ),
                "cliente@example.com",
                Map.of(
                        "customerName",
                        "Cliente Teste"
                ),
                scheduledAt,
                NOW.plusSeconds(172800)
        );
    }
}
