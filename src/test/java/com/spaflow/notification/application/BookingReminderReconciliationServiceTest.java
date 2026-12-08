package com.spaflow.notification.application;

import com.spaflow.notification.application.port.in.NotificationEnqueueUseCase;
import com.spaflow.notification.application.port.in.NotificationEnqueueUseCase.EnqueueCommand;
import com.spaflow.notification.application.port.in.NotificationEnqueueUseCase.EnqueueResult;
import com.spaflow.notification.application.port.out.*;
import com.spaflow.notification.application.port.out.BookingNotificationContextPort.BookingContext;
import com.spaflow.notification.application.port.out.BookingReminderReconciliationPort.ReminderCandidate;
import com.spaflow.notification.application.service.BookingReminderReconciliationService;
import com.spaflow.notification.application.service.BookingReminderReconciliationService.Outcome;
import com.spaflow.notification.domain.model.NotificationChannel;
import com.spaflow.notification.domain.model.NotificationEventType;
import com.spaflow.notification.domain.model.NotificationPreference;
import com.spaflow.notification.domain.model.NotificationReference;
import com.spaflow.notification.domain.service.NotificationIdempotencyKeyFactory;
import com.spaflow.shared.application.port.out.DatabaseTimePort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;
import java.time.ZoneId;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class BookingReminderReconciliationServiceTest {

    private static final UUID TENANT_ID =
            UUID.randomUUID();

    private static final UUID BOOKING_ID =
            UUID.randomUUID();

    private static final UUID NOTIFICATION_ID =
            UUID.randomUUID();

    private static final Instant NOW =
            Instant.parse("2026-12-08T15:00:00Z");

    private static final Instant START =
            NOW.plusSeconds(172800);

    private static final Instant SCHEDULED =
            START.minusSeconds(86400);

    private static final NotificationEventType EVENT =
            NotificationEventType.BOOKING_REMINDER;

    private static final NotificationChannel CHANNEL =
            NotificationChannel.EMAIL;

    private BookingNotificationContextPort contexts;

    private NotificationPreferenceRepositoryPort preferences;

    private NotificationTemplateRepositoryPort templates;

    private NotificationOutboxRepositoryPort outbox;

    private NotificationEnqueueUseCase enqueue;

    private NotificationReminderReactivationPort reactivation;

    private NotificationPayloadCryptoPort crypto;

    private NotificationTemplateLockPort lock;

    private DatabaseTimePort databaseTime;

    private BookingReminderReconciliationService service;

    @BeforeEach
    void setUp() {

        contexts = mock(BookingNotificationContextPort.class);
        preferences = mock(NotificationPreferenceRepositoryPort.class);
        templates = mock(NotificationTemplateRepositoryPort.class);
        outbox = mock(NotificationOutboxRepositoryPort.class);
        enqueue = mock(NotificationEnqueueUseCase.class);
        reactivation = mock(NotificationReminderReactivationPort.class);
        crypto = mock(NotificationPayloadCryptoPort.class);
        lock = mock(NotificationTemplateLockPort.class);
        databaseTime = mock(DatabaseTimePort.class);

        service = new BookingReminderReconciliationService(
                contexts,
                preferences,
                templates,
                outbox,
                enqueue,
                reactivation,
                crypto,
                lock,
                databaseTime
        );

        when(databaseTime.now())
                .thenReturn(NOW);
    }

    @Test
    void shouldSkipDisabledPreference() {

        when(preferences.findByEventAndChannel(
                TENANT_ID,
                EVENT,
                CHANNEL
        )).thenReturn(Optional.of(preference(false)));

        assertEquals(
                Outcome.DISABLED,
                service.reconcile(candidate(null))
        );

        verifyNoInteractions(
                contexts,
                enqueue,
                reactivation,
                crypto
        );
    }

    @Test
    void shouldSkipMissingPreference() {

        when(preferences.findByEventAndChannel(
                TENANT_ID,
                EVENT,
                CHANNEL
        )).thenReturn(Optional.empty());

        assertEquals(
                Outcome.DISABLED,
                service.reconcile(candidate(null))
        );

        verifyNoInteractions(contexts, enqueue, reactivation);
    }

    @Test
    void shouldAcquireLockBeforeReadingPreference() {

        when(preferences.findByEventAndChannel(
                TENANT_ID,
                EVENT,
                CHANNEL
        )).thenReturn(Optional.empty());

        service.reconcile(candidate(null));

        var order = inOrder(lock, preferences);

        order.verify(lock).lock(
                TENANT_ID,
                EVENT,
                CHANNEL
        );

        order.verify(preferences)
                .findByEventAndChannel(
                        TENANT_ID,
                        EVENT,
                        CHANNEL
                );
    }

    @Test
    void shouldSkipMissingBooking() {

        enablePreference();

        when(contexts.findById(
                TENANT_ID,
                BOOKING_ID
        )).thenReturn(Optional.empty());

        assertEquals(
                Outcome.INELIGIBLE,
                service.reconcile(candidate(null))
        );

        verifyNoInteractions(enqueue, reactivation);
    }

    @Test
    void shouldSkipCancelledBooking() {

        prepareContext(
                TENANT_ID,
                1,
                "CANCELLED",
                START,
                "cliente@example.com"
        );

        assertEquals(
                Outcome.INELIGIBLE,
                service.reconcile(candidate(null))
        );

        verifyNoInteractions(enqueue, reactivation);
    }

    @Test
    void shouldSkipPendingBooking() {

        prepareContext(
                TENANT_ID,
                1,
                "PENDING_CONFIRMATION",
                START,
                "cliente@example.com"
        );

        assertEquals(
                Outcome.INELIGIBLE,
                service.reconcile(candidate(null))
        );

        verifyNoInteractions(enqueue, reactivation);
    }

    @Test
    void shouldSkipObsoleteScheduleRevision() {

        prepareContext(
                TENANT_ID,
                2,
                "CONFIRMED",
                START,
                "cliente@example.com"
        );

        assertEquals(
                Outcome.INELIGIBLE,
                service.reconcile(candidate(null))
        );

        verifyNoInteractions(enqueue, reactivation);
    }

    @Test
    void shouldRejectContextFromAnotherTenant() {

        prepareContext(
                UUID.randomUUID(),
                1,
                "CONFIRMED",
                START,
                "cliente@example.com"
        );

        assertThrows(
                IllegalStateException.class,
                () -> service.reconcile(candidate(null))
        );

        verifyNoInteractions(enqueue, reactivation);
    }

    @Test
    void shouldNotCreateRetroactiveReminder() {

        prepareContext(
                TENANT_ID,
                1,
                "CONFIRMED",
                NOW.plusSeconds(3600),
                "cliente@example.com"
        );

        assertEquals(
                Outcome.INELIGIBLE,
                service.reconcile(candidate(null))
        );

        verifyNoInteractions(enqueue, reactivation);
    }

    @Test
    void shouldSkipMissingDestination() {

        prepareContext(
                TENANT_ID,
                1,
                "CONFIRMED",
                START,
                null
        );

        assertEquals(
                Outcome.DESTINATION_UNAVAILABLE,
                service.reconcile(candidate(null))
        );

        verifyNoInteractions(enqueue, reactivation);
    }

    @Test
    void shouldEnqueueMissingReminder() {

        prepareEligibleContext();

        when(enqueue.enqueue(any(EnqueueCommand.class)))
                .thenReturn(
                        new EnqueueResult(
                                NotificationEnqueueUseCase.Outcome.ENQUEUED,
                                NOTIFICATION_ID
                        )
                );

        assertEquals(
                Outcome.ENQUEUED,
                service.reconcile(candidate(null))
        );

        var captor =
                ArgumentCaptor.forClass(EnqueueCommand.class);

        verify(enqueue).enqueue(captor.capture());

        var command = captor.getValue();

        assertEquals(TENANT_ID, command.tenantId());
        assertEquals(EVENT, command.eventType());
        assertEquals(CHANNEL, command.channel());
        assertEquals(SCHEDULED, command.scheduledAt());
        assertEquals(START, command.expiresAt());
        assertEquals(
                "cliente@example.com",
                command.destination()
        );

        assertEquals(
                NotificationReference.booking(BOOKING_ID, 1),
                command.reference()
        );

        verifyNoInteractions(reactivation);
    }

    @Test
    void shouldHandleIdempotentEnqueue() {

        prepareEligibleContext();

        when(enqueue.enqueue(any(EnqueueCommand.class)))
                .thenReturn(
                        new EnqueueResult(
                                NotificationEnqueueUseCase.Outcome.ALREADY_ENQUEUED,
                                NOTIFICATION_ID
                        )
                );

        assertEquals(
                Outcome.ALREADY_EXISTS,
                service.reconcile(candidate(null))
        );

        verifyNoInteractions(reactivation);
    }

    @Test
    void shouldSkipWhenTemplateIsNotConfigured() {

        prepareEligibleContext();

        when(enqueue.enqueue(any(EnqueueCommand.class)))
                .thenReturn(
                        new EnqueueResult(
                                NotificationEnqueueUseCase.Outcome.TEMPLATE_NOT_CONFIGURED,
                                null
                        )
                );

        assertEquals(
                Outcome.TEMPLATE_NOT_CONFIGURED,
                service.reconcile(candidate(null))
        );
    }

    @Test
    void shouldSkipExpiredEnqueue() {

        prepareEligibleContext();

        when(enqueue.enqueue(any(EnqueueCommand.class)))
                .thenReturn(
                        new EnqueueResult(
                                NotificationEnqueueUseCase.Outcome.EXPIRED,
                                null
                        )
                );

        assertEquals(
                Outcome.INELIGIBLE,
                service.reconcile(candidate(null))
        );
    }

    @Test
    void shouldNotRecreateMissingCancelledNotification() {

        prepareEligibleContext();

        assertEquals(
                Outcome.CONCURRENT_MODIFICATION,
                service.reconcile(candidate(NOTIFICATION_ID))
        );

        verifyNoInteractions(enqueue, reactivation, crypto);
    }

    @Test
    void shouldPropagateEnqueueFailure() {

        prepareEligibleContext();

        when(enqueue.enqueue(any(EnqueueCommand.class)))
                .thenThrow(
                        new IllegalStateException(
                                "Persistence failure"
                        )
                );

        assertThrows(
                IllegalStateException.class,
                () -> service.reconcile(candidate(null))
        );

        verifyNoInteractions(reactivation);
    }

    @Test
    void shouldRejectNullCandidate() {

        assertThrows(
                NullPointerException.class,
                () -> service.reconcile(null)
        );

        verifyNoInteractions(
                lock,
                preferences,
                contexts,
                enqueue,
                reactivation
        );
    }

    private void enablePreference() {

        when(preferences.findByEventAndChannel(
                TENANT_ID,
                EVENT,
                CHANNEL
        )).thenReturn(Optional.of(preference(true)));
    }

    private NotificationPreference preference(
            boolean enabled
    ) {

        return NotificationPreference.create(
                TENANT_ID,
                EVENT,
                CHANNEL,
                enabled,
                1440,
                NOW.minusSeconds(60)
        );
    }

    private ReminderCandidate candidate(
            UUID cancelledNotificationId
    ) {

        return new ReminderCandidate(
                TENANT_ID,
                BOOKING_ID,
                1,
                CHANNEL,
                SCHEDULED,
                START,
                cancelledNotificationId
        );
    }

    private void prepareEligibleContext() {

        prepareContext(
                TENANT_ID,
                1,
                "CONFIRMED",
                START,
                "cliente@example.com"
        );

        String key = new NotificationIdempotencyKeyFactory()
                .create(
                        TENANT_ID,
                        EVENT,
                        CHANNEL,
                        NotificationReference.booking(
                                BOOKING_ID,
                                1
                        )
                );

        when(outbox.findByIdempotencyKey(
                TENANT_ID,
                EVENT,
                CHANNEL,
                key
        )).thenReturn(Optional.empty());
    }

    private void prepareContext(
            UUID tenantId,
            long revision,
            String status,
            Instant start,
            String email
    ) {

        enablePreference();

        var context = new BookingContext(
                tenantId,
                BOOKING_ID,
                revision,
                status,
                "Spa da Lu",
                "Cliente Teste",
                email,
                null,
                "Massagem Relaxante",
                "Ana Oliveira",
                ZoneId.of("America/Sao_Paulo"),
                start,
                start.plusSeconds(3600),
                null
        );

        when(contexts.findById(
                TENANT_ID,
                BOOKING_ID
        )).thenReturn(Optional.of(context));
    }
}
