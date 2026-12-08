package com.spaflow.notification.application;

import com.spaflow.notification.application.port.in.NotificationEnqueueUseCase;
import com.spaflow.notification.application.port.in.NotificationEnqueueUseCase.EnqueueCommand;
import com.spaflow.notification.application.port.out.BookingNotificationContextPort;
import com.spaflow.notification.application.port.out.BookingNotificationContextPort.BookingContext;
import com.spaflow.notification.application.port.out.NotificationPreferenceRepositoryPort;
import com.spaflow.notification.application.port.out.NotificationTemplateLockPort;
import com.spaflow.notification.application.usecase.BookingNotificationApplicationService;
import com.spaflow.notification.domain.exception.NotificationDomainException;
import com.spaflow.notification.domain.model.NotificationChannel;
import com.spaflow.notification.domain.model.NotificationEventType;
import com.spaflow.notification.domain.model.NotificationPreference;
import com.spaflow.notification.domain.model.NotificationReference;
import com.spaflow.shared.application.port.out.DatabaseTimePort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class BookingNotificationApplicationServiceTest {

    private static final Instant NOW =
            Instant.parse("2026-12-07T15:00:00Z");

    private static final Instant START =
            Instant.parse("2026-12-10T17:00:00Z");

    private static final Instant END =
            START.plus(Duration.ofHours(1));

    private static final Instant EXPIRATION =
            NOW.plus(Duration.ofMinutes(30));

    private static final ZoneId ZONE =
            ZoneId.of("America/Sao_Paulo");

    private static final UUID TENANT_ID =
            UUID.randomUUID();

    private static final UUID BOOKING_ID =
            UUID.randomUUID();

    private BookingNotificationContextPort contexts;

    private NotificationEnqueueUseCase enqueue;

    private NotificationPreferenceRepositoryPort preferences;

    private NotificationTemplateLockPort lock;

    private DatabaseTimePort databaseTime;

    private BookingNotificationApplicationService service;

    @BeforeEach
    void setUp() {

        contexts = mock(
                BookingNotificationContextPort.class
        );

        enqueue = mock(
                NotificationEnqueueUseCase.class
        );

        preferences = mock(
                NotificationPreferenceRepositoryPort.class
        );

        lock = mock(
                NotificationTemplateLockPort.class
        );

        databaseTime = mock(
                DatabaseTimePort.class
        );

        service = new BookingNotificationApplicationService(
                contexts,
                enqueue,
                preferences,
                lock,
                databaseTime
        );

        when(databaseTime.now())
                .thenReturn(NOW);

        when(preferences.findByEventAndChannel(
                any(UUID.class),
                any(NotificationEventType.class),
                any(NotificationChannel.class)
        )).thenReturn(Optional.empty());
    }

    @Test
    void shouldEnqueueBookingRequestedForBothChannels() {

        registerContext(
                "PENDING_CONFIRMATION",
                0,
                EXPIRATION
        );

        service.bookingRequested(
                TENANT_ID,
                BOOKING_ID
        );

        List<EnqueueCommand> commands =
                captureCommands(2);

        assertThat(commands)
                .extracting(EnqueueCommand::eventType)
                .containsOnly(
                        NotificationEventType.BOOKING_REQUESTED
                );

        assertThat(commands)
                .extracting(EnqueueCommand::channel)
                .containsExactlyInAnyOrder(
                        NotificationChannel.EMAIL,
                        NotificationChannel.SMS
                );

        assertThat(commands)
                .allSatisfy(command -> {

                    assertThat(command.tenantId())
                            .isEqualTo(TENANT_ID);

                    assertThat(command.reference())
                            .isEqualTo(
                                    NotificationReference.booking(
                                            BOOKING_ID,
                                            0
                                    )
                            );

                    assertThat(command.scheduledAt())
                            .isEqualTo(NOW);

                    assertThat(command.expiresAt())
                            .isEqualTo(EXPIRATION);
                });
    }

    @Test
    void shouldNotEnqueueRequestedForConfirmedBooking() {

        registerContext(
                "CONFIRMED",
                0,
                null
        );

        service.bookingRequested(
                TENANT_ID,
                BOOKING_ID
        );

        verifyNoInteractions(enqueue);
    }

    @Test
    void shouldNotEnqueueExpiredBookingRequest() {

        registerContext(
                "PENDING_CONFIRMATION",
                0,
                NOW.minusSeconds(1)
        );

        service.bookingRequested(
                TENANT_ID,
                BOOKING_ID
        );

        verifyNoInteractions(enqueue);
    }

    @Test
    void shouldUseBookingStartWhenRequestHasNoExpiration() {

        registerContext(
                "PENDING_CONFIRMATION",
                0,
                null
        );

        service.bookingRequested(
                TENANT_ID,
                BOOKING_ID
        );

        assertThat(captureCommands(2))
                .allSatisfy(command ->
                        assertThat(command.expiresAt())
                                .isEqualTo(START)
                );
    }

    @Test
    void shouldEnqueueBookingConfirmed() {

        registerContext(
                "CONFIRMED",
                0,
                null
        );

        service.bookingConfirmed(
                TENANT_ID,
                BOOKING_ID
        );

        assertThat(captureCommands(2))
                .allSatisfy(command -> {

                    assertThat(command.eventType())
                            .isEqualTo(
                                    NotificationEventType.BOOKING_CONFIRMED
                            );

                    assertThat(command.expiresAt())
                            .isEqualTo(START);
                });
    }

    @Test
    void shouldNotConfirmPendingBookingNotification() {

        registerContext(
                "PENDING_CONFIRMATION",
                0,
                EXPIRATION
        );

        service.bookingConfirmed(
                TENANT_ID,
                BOOKING_ID
        );

        verifyNoInteractions(enqueue);
    }

    @Test
    void shouldScheduleRemindersWithDifferentChannelOffsets() {

        registerContext(
                "CONFIRMED",
                0,
                null
        );

        enableReminder(
                NotificationChannel.EMAIL,
                1440
        );

        enableReminder(
                NotificationChannel.SMS,
                120
        );

        service.bookingConfirmed(
                TENANT_ID,
                BOOKING_ID
        );

        List<EnqueueCommand> commands =
                captureCommands(4);

        EnqueueCommand email =
                findReminder(
                        commands,
                        NotificationChannel.EMAIL
                );

        EnqueueCommand sms =
                findReminder(
                        commands,
                        NotificationChannel.SMS
                );

        assertThat(email.scheduledAt())
                .isEqualTo(
                        START.minus(Duration.ofHours(24))
                );

        assertThat(sms.scheduledAt())
                .isEqualTo(
                        START.minus(Duration.ofHours(2))
                );

        assertThat(email.expiresAt())
                .isEqualTo(START);

        assertThat(sms.expiresAt())
                .isEqualTo(START);
    }

    @Test
    void shouldNotScheduleDisabledReminder() {

        registerContext(
                "CONFIRMED",
                0,
                null
        );

        NotificationPreference disabled =
                NotificationPreference.create(
                        TENANT_ID,
                        NotificationEventType.BOOKING_REMINDER,
                        NotificationChannel.EMAIL,
                        false,
                        1440,
                        NOW
                );

        when(preferences.findByEventAndChannel(
                TENANT_ID,
                NotificationEventType.BOOKING_REMINDER,
                NotificationChannel.EMAIL
        )).thenReturn(Optional.of(disabled));

        service.bookingConfirmed(
                TENANT_ID,
                BOOKING_ID
        );

        assertThat(captureCommands(2))
                .noneMatch(command ->
                        command.eventType()
                                == NotificationEventType.BOOKING_REMINDER
                );
    }

    @Test
    void shouldSkipReminderWhenScheduledTimeHasPassed() {

        registerContext(
                "CONFIRMED",
                0,
                null
        );

        enableReminder(
                NotificationChannel.EMAIL,
                1440
        );

        when(databaseTime.now())
                .thenReturn(
                        START.minus(Duration.ofHours(2))
                );

        service.bookingConfirmed(
                TENANT_ID,
                BOOKING_ID
        );

        assertThat(captureCommands(2))
                .noneMatch(command ->
                        command.eventType()
                                == NotificationEventType.BOOKING_REMINDER
                );
    }

    @Test
    void shouldEnqueueCancellationWithTwentyFourHourValidity() {

        registerContext(
                "CANCELLED",
                2,
                null
        );

        service.bookingCancelled(
                TENANT_ID,
                BOOKING_ID
        );

        assertThat(captureCommands(2))
                .allSatisfy(command -> {

                    assertThat(command.eventType())
                            .isEqualTo(
                                    NotificationEventType.BOOKING_CANCELLED
                            );

                    assertThat(command.expiresAt())
                            .isEqualTo(
                                    NOW.plus(Duration.ofHours(24))
                            );

                    assertThat(command.reference())
                            .isEqualTo(
                                    NotificationReference.booking(
                                            BOOKING_ID,
                                            2
                                    )
                            );
                });
    }

    @Test
    void shouldNotEnqueueCancellationForActiveBooking() {

        registerContext(
                "CONFIRMED",
                0,
                null
        );

        service.bookingCancelled(
                TENANT_ID,
                BOOKING_ID
        );

        verifyNoInteractions(enqueue);
    }

    @Test
    void shouldEnqueueRescheduleUsingCurrentRevision() {

        registerContext(
                "CONFIRMED",
                3,
                null
        );

        enableReminder(
                NotificationChannel.EMAIL,
                1440
        );

        service.bookingRescheduled(
                TENANT_ID,
                BOOKING_ID
        );

        List<EnqueueCommand> commands =
                captureCommands(3);

        assertThat(commands)
                .allSatisfy(command ->
                        assertThat(command.reference())
                                .isEqualTo(
                                        NotificationReference.booking(
                                                BOOKING_ID,
                                                3
                                        )
                                )
                );

        assertThat(commands)
                .extracting(EnqueueCommand::eventType)
                .containsExactlyInAnyOrder(
                        NotificationEventType.BOOKING_RESCHEDULED,
                        NotificationEventType.BOOKING_RESCHEDULED,
                        NotificationEventType.BOOKING_REMINDER
                );
    }

    @Test
    void shouldNotScheduleReminderForPendingReschedule() {

        registerContext(
                "PENDING_CONFIRMATION",
                1,
                EXPIRATION
        );

        enableReminder(
                NotificationChannel.EMAIL,
                1440
        );

        service.bookingRescheduled(
                TENANT_ID,
                BOOKING_ID
        );

        assertThat(captureCommands(2))
                .allSatisfy(command -> {

                    assertThat(command.eventType())
                            .isEqualTo(
                                    NotificationEventType.BOOKING_RESCHEDULED
                            );

                    assertThat(command.expiresAt())
                            .isEqualTo(EXPIRATION);
                });

        verifyNoInteractions(lock);
    }

    @Test
    void shouldNotEnqueueRescheduleForCancelledBooking() {

        registerContext(
                "CANCELLED",
                1,
                null
        );

        service.bookingRescheduled(
                TENANT_ID,
                BOOKING_ID
        );

        verifyNoInteractions(enqueue);
    }

    @Test
    void shouldRenderDatesUsingTenantTimezone() {

        registerContext(
                "CONFIRMED",
                0,
                null
        );

        service.bookingConfirmed(
                TENANT_ID,
                BOOKING_ID
        );

        assertThat(captureCommands(2))
                .allSatisfy(command -> {

                    assertThat(command.variables())
                            .containsEntry(
                                    "bookingDate",
                                    "10/12/2026"
                            )
                            .containsEntry(
                                    "bookingTime",
                                    "14:00"
                            )
                            .containsEntry(
                                    "bookingEndTime",
                                    "15:00"
                            )
                            .containsEntry(
                                    "tenantName",
                                    "Spa da Lu"
                            )
                            .containsEntry(
                                    "serviceName",
                                    "Massagem Relaxante"
                            )
                            .containsEntry(
                                    "bookingReference",
                                    BOOKING_ID.toString()
                            );
                });
    }

    @Test
    void shouldUsePersistedCustomerDestinations() {

        registerContext(
                "CONFIRMED",
                0,
                null
        );

        service.bookingConfirmed(
                TENANT_ID,
                BOOKING_ID
        );

        List<EnqueueCommand> commands =
                captureCommands(2);

        assertThat(commands)
                .filteredOn(command ->
                        command.channel()
                                == NotificationChannel.EMAIL
                )
                .extracting(EnqueueCommand::destination)
                .containsExactly("cliente@example.com");

        assertThat(commands)
                .filteredOn(command ->
                        command.channel()
                                == NotificationChannel.SMS
                )
                .extracting(EnqueueCommand::destination)
                .containsExactly("+5511999999999");
    }

    @Test
    void shouldRejectMissingBookingContext() {

        when(contexts.findById(
                TENANT_ID,
                BOOKING_ID
        )).thenReturn(Optional.empty());

        assertThatThrownBy(() ->
                service.bookingConfirmed(
                        TENANT_ID,
                        BOOKING_ID
                )
        ).isInstanceOf(
                NotificationDomainException.class
        );

        verifyNoInteractions(enqueue);
    }

    @Test
    void shouldNotLoadBookingFromAnotherTenant() {

        UUID anotherTenant =
                UUID.randomUUID();

        when(contexts.findById(
                anotherTenant,
                BOOKING_ID
        )).thenReturn(Optional.empty());

        assertThatThrownBy(() ->
                service.bookingConfirmed(
                        anotherTenant,
                        BOOKING_ID
                )
        ).isInstanceOf(
                NotificationDomainException.class
        );

        verify(contexts).findById(
                anotherTenant,
                BOOKING_ID
        );

        verifyNoInteractions(enqueue);
    }

    @Test
    void shouldLockReminderPreferenceBeforeReadingIt() {

        registerContext(
                "CONFIRMED",
                0,
                null
        );

        enableReminder(
                NotificationChannel.EMAIL,
                1440
        );

        service.bookingConfirmed(
                TENANT_ID,
                BOOKING_ID
        );

        var order = inOrder(
                lock,
                preferences
        );

        order.verify(lock).lock(
                TENANT_ID,
                NotificationEventType.BOOKING_REMINDER,
                NotificationChannel.EMAIL
        );

        order.verify(preferences)
                .findByEventAndChannel(
                        TENANT_ID,
                        NotificationEventType.BOOKING_REMINDER,
                        NotificationChannel.EMAIL
                );

        order.verify(lock).lock(
                TENANT_ID,
                NotificationEventType.BOOKING_REMINDER,
                NotificationChannel.SMS
        );

        order.verify(preferences)
                .findByEventAndChannel(
                        TENANT_ID,
                        NotificationEventType.BOOKING_REMINDER,
                        NotificationChannel.SMS
                );
    }

    @Test
    void shouldPropagateEnqueueFailure() {

        registerContext(
                "CONFIRMED",
                0,
                null
        );

        when(enqueue.enqueue(
                any(EnqueueCommand.class)
        )).thenThrow(
                new NotificationDomainException(
                        "Notification persistence failed"
                )
        );

        assertThatThrownBy(() ->
                service.bookingConfirmed(
                        TENANT_ID,
                        BOOKING_ID
                )
        ).isInstanceOf(
                NotificationDomainException.class
        );
    }

    private void registerContext(
            String status,
            long revision,
            Instant expiresAt
    ) {

        BookingContext context =
                new BookingContext(
                        TENANT_ID,
                        BOOKING_ID,
                        revision,
                        status,
                        "Spa da Lu",
                        "Cliente Teste",
                        "cliente@example.com",
                        "+5511999999999",
                        "Massagem Relaxante",
                        "Ana Oliveira",
                        ZONE,
                        START,
                        END,
                        expiresAt
                );

        when(contexts.findById(
                TENANT_ID,
                BOOKING_ID
        )).thenReturn(Optional.of(context));
    }

    private void enableReminder(
            NotificationChannel channel,
            int offset
    ) {

        NotificationPreference preference =
                NotificationPreference.create(
                        TENANT_ID,
                        NotificationEventType.BOOKING_REMINDER,
                        channel,
                        true,
                        offset,
                        NOW
                );

        when(preferences.findByEventAndChannel(
                TENANT_ID,
                NotificationEventType.BOOKING_REMINDER,
                channel
        )).thenReturn(Optional.of(preference));
    }

    private List<EnqueueCommand> captureCommands(
            int expected
    ) {

        ArgumentCaptor<EnqueueCommand> captor =
                ArgumentCaptor.forClass(
                        EnqueueCommand.class
                );

        verify(enqueue, times(expected))
                .enqueue(captor.capture());

        return captor.getAllValues();
    }

    private EnqueueCommand findReminder(
            List<EnqueueCommand> commands,
            NotificationChannel channel
    ) {

        return commands.stream()
                .filter(command ->
                        command.eventType()
                                == NotificationEventType.BOOKING_REMINDER
                )
                .filter(command ->
                        command.channel() == channel
                )
                .findFirst()
                .orElseThrow();
    }
}
