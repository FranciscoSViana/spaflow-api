package com.spaflow.notification.application;

import com.spaflow.notification.application.port.out.BookingReminderMaintenancePort;
import com.spaflow.notification.application.port.out.NotificationTemplateLockPort;
import com.spaflow.notification.application.service.BookingReminderMaintenanceService;
import com.spaflow.notification.domain.model.NotificationChannel;
import com.spaflow.notification.domain.model.NotificationEventType;
import com.spaflow.notification.domain.model.NotificationPreference;
import com.spaflow.shared.application.port.out.DatabaseTimePort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class BookingReminderMaintenanceServiceTest {

    private static final UUID TENANT_ID =
            UUID.randomUUID();

    private static final UUID BOOKING_ID =
            UUID.randomUUID();

    private static final Instant NOW =
            Instant.parse("2026-12-08T15:00:00Z");

    private BookingReminderMaintenancePort maintenance;

    private NotificationTemplateLockPort lock;

    private DatabaseTimePort databaseTime;

    private BookingReminderMaintenanceService service;

    @BeforeEach
    void setUp() {

        maintenance =
                mock(BookingReminderMaintenancePort.class);

        lock =
                mock(NotificationTemplateLockPort.class);

        databaseTime =
                mock(DatabaseTimePort.class);

        when(databaseTime.now())
                .thenReturn(NOW);

        service = new BookingReminderMaintenanceService(
                maintenance,
                lock,
                databaseTime
        );
    }

    @Test
    void shouldCancelObsoleteReminders() {

        service.bookingChanged(
                TENANT_ID,
                BOOKING_ID
        );

        verify(maintenance).cancelObsolete(
                TENANT_ID,
                BOOKING_ID,
                NOW
        );

        verifyNoMoreInteractions(maintenance);
    }

    @Test
    void shouldAcquireChannelLocksInDeterministicOrder() {

        service.bookingChanged(
                TENANT_ID,
                BOOKING_ID
        );

        var order = inOrder(
                lock,
                databaseTime,
                maintenance
        );

        order.verify(lock).lock(
                TENANT_ID,
                NotificationEventType.BOOKING_REMINDER,
                NotificationChannel.EMAIL
        );

        order.verify(lock).lock(
                TENANT_ID,
                NotificationEventType.BOOKING_REMINDER,
                NotificationChannel.SMS
        );

        order.verify(databaseTime).now();

        order.verify(maintenance).cancelObsolete(
                TENANT_ID,
                BOOKING_ID,
                NOW
        );
    }

    @Test
    void shouldCancelRemindersWhenPreferenceIsDisabled() {

        var previous = preference(
                NotificationChannel.EMAIL,
                true,
                1440
        );

        var current = previous.disable(NOW);

        service.preferenceChanged(
                previous,
                current
        );

        verify(maintenance).cancelByChannel(
                TENANT_ID,
                NotificationChannel.EMAIL,
                NOW
        );

        verifyNoMoreInteractions(maintenance);
    }

    @Test
    void shouldRescheduleWhenReminderOffsetChanges() {

        var previous = preference(
                NotificationChannel.EMAIL,
                true,
                1440
        );

        var current = previous.update(
                true,
                120,
                NOW
        );

        service.preferenceChanged(
                previous,
                current
        );

        var order = inOrder(
                lock,
                maintenance
        );

        order.verify(lock).lock(
                TENANT_ID,
                NotificationEventType.BOOKING_REMINDER,
                NotificationChannel.EMAIL
        );

        order.verify(maintenance).cancelInvalidPending(
                TENANT_ID,
                NotificationChannel.EMAIL,
                120,
                NOW
        );

        order.verify(maintenance).reschedulePending(
                TENANT_ID,
                NotificationChannel.EMAIL,
                120,
                NOW
        );

        verifyNoMoreInteractions(maintenance);
    }

    @Test
    void shouldMaintainChannelIsolation() {

        var previous = preference(
                NotificationChannel.SMS,
                true,
                1440
        );

        service.preferenceChanged(
                previous,
                previous.disable(NOW)
        );

        verify(maintenance).cancelByChannel(
                TENANT_ID,
                NotificationChannel.SMS,
                NOW
        );

        verifyNoMoreInteractions(maintenance);
    }

    @Test
    void shouldReconcilePendingRemindersOnEnable() {

        var previous = preference(
                NotificationChannel.EMAIL,
                false,
                1440
        );

        service.preferenceChanged(
                previous,
                previous.enable(NOW)
        );

        verify(maintenance).cancelInvalidPending(
                TENANT_ID,
                NotificationChannel.EMAIL,
                1440,
                NOW
        );

        verify(maintenance).reschedulePending(
                TENANT_ID,
                NotificationChannel.EMAIL,
                1440,
                NOW
        );
    }

    @Test
    void shouldHandleNewEnabledPreference() {

        var current = preference(
                NotificationChannel.EMAIL,
                true,
                120
        );

        service.preferenceChanged(
                null,
                current
        );

        verify(maintenance).cancelInvalidPending(
                TENANT_ID,
                NotificationChannel.EMAIL,
                120,
                NOW
        );

        verify(maintenance).reschedulePending(
                TENANT_ID,
                NotificationChannel.EMAIL,
                120,
                NOW
        );
    }

    @Test
    void shouldHandleNewDisabledPreference() {

        var current = preference(
                NotificationChannel.SMS,
                false,
                1440
        );

        service.preferenceChanged(
                null,
                current
        );

        verify(maintenance).cancelByChannel(
                TENANT_ID,
                NotificationChannel.SMS,
                NOW
        );
    }

    @Test
    void shouldIgnoreUnchangedPreference() {

        var current = preference(
                NotificationChannel.EMAIL,
                true,
                1440
        );

        service.preferenceChanged(
                current,
                current
        );

        verifyNoInteractions(
                maintenance,
                lock,
                databaseTime
        );
    }

    @Test
    void shouldIgnoreNonReminderPreference() {

        var current = NotificationPreference.create(
                TENANT_ID,
                NotificationEventType.PAYMENT_RECEIVED,
                NotificationChannel.EMAIL,
                true,
                null,
                NOW
        );

        service.preferenceChanged(
                null,
                current
        );

        verifyNoInteractions(
                maintenance,
                lock,
                databaseTime
        );
    }

    @Test
    void shouldRejectMismatchedPreferenceIdentity() {

        var previous = preference(
                NotificationChannel.EMAIL,
                true,
                1440
        );

        var current = preference(
                NotificationChannel.SMS,
                true,
                120
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> service.preferenceChanged(
                        previous,
                        current
                )
        );

        verifyNoInteractions(
                maintenance,
                lock,
                databaseTime
        );
    }

    @Test
    void shouldRejectMissingTenant() {

        assertThrows(
                NullPointerException.class,
                () -> service.bookingChanged(
                        null,
                        BOOKING_ID
                )
        );

        verifyNoInteractions(
                maintenance,
                lock,
                databaseTime
        );
    }

    @Test
    void shouldRejectMissingBooking() {

        assertThrows(
                NullPointerException.class,
                () -> service.bookingChanged(
                        TENANT_ID,
                        null
                )
        );

        verifyNoInteractions(
                maintenance,
                lock,
                databaseTime
        );
    }

    @Test
    void shouldPropagatePersistenceFailure() {

        IllegalStateException failure =
                new IllegalStateException(
                        "Reminder maintenance failed"
                );

        when(maintenance.cancelObsolete(
                TENANT_ID,
                BOOKING_ID,
                NOW
        )).thenThrow(failure);

        assertSame(
                failure,
                assertThrows(
                        IllegalStateException.class,
                        () -> service.bookingChanged(
                                TENANT_ID,
                                BOOKING_ID
                        )
                )
        );
    }

    @Test
    void shouldNotRescheduleWhenCancellationFails() {

        var previous = preference(
                NotificationChannel.EMAIL,
                true,
                1440
        );

        var current = previous.update(
                true,
                120,
                NOW
        );

        when(maintenance.cancelInvalidPending(
                TENANT_ID,
                NotificationChannel.EMAIL,
                120,
                NOW
        )).thenThrow(
                new IllegalStateException(
                        "Persistence failure"
                )
        );

        assertThrows(
                IllegalStateException.class,
                () -> service.preferenceChanged(
                        previous,
                        current
                )
        );

        verify(maintenance, never())
                .reschedulePending(
                        any(),
                        any(),
                        anyInt(),
                        any()
                );
    }

    private NotificationPreference preference(
            NotificationChannel channel,
            boolean enabled,
            int offset
    ) {

        return NotificationPreference.create(
                TENANT_ID,
                NotificationEventType.BOOKING_REMINDER,
                channel,
                enabled,
                offset,
                NOW.minusSeconds(60)
        );
    }
}
