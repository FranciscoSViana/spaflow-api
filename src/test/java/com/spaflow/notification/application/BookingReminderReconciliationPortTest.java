package com.spaflow.notification.application;

import com.spaflow.notification.application.port.out.BookingReminderReconciliationPort.ReminderCandidate;
import com.spaflow.notification.domain.model.NotificationChannel;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class BookingReminderReconciliationPortTest {

    private static final UUID TENANT_ID =
            UUID.randomUUID();

    private static final UUID BOOKING_ID =
            UUID.randomUUID();

    private static final Instant SCHEDULED_AT =
            Instant.parse("2026-12-10T15:00:00Z");

    private static final Instant EXPIRES_AT =
            Instant.parse("2026-12-10T17:00:00Z");

    @Test
    void shouldCreateCandidateForNewReminder() {

        var candidate = candidate(null);

        assertEquals(TENANT_ID, candidate.tenantId());
        assertEquals(BOOKING_ID, candidate.bookingId());
        assertEquals(1L, candidate.scheduleRevision());
        assertEquals(
                NotificationChannel.EMAIL,
                candidate.channel()
        );

        assertFalse(candidate.requiresReactivation());
    }

    @Test
    void shouldIdentifyCandidateForReactivation() {

        UUID notificationId = UUID.randomUUID();

        var candidate = candidate(notificationId);

        assertTrue(candidate.requiresReactivation());

        assertEquals(
                notificationId,
                candidate.cancelledNotificationId()
        );
    }

    @Test
    void shouldRejectMissingTenant() {

        assertThrows(
                NullPointerException.class,
                () -> new ReminderCandidate(
                        null,
                        BOOKING_ID,
                        1L,
                        NotificationChannel.EMAIL,
                        SCHEDULED_AT,
                        EXPIRES_AT,
                        null
                )
        );
    }

    @Test
    void shouldRejectMissingBooking() {

        assertThrows(
                NullPointerException.class,
                () -> new ReminderCandidate(
                        TENANT_ID,
                        null,
                        1L,
                        NotificationChannel.EMAIL,
                        SCHEDULED_AT,
                        EXPIRES_AT,
                        null
                )
        );
    }

    @Test
    void shouldRejectMissingChannel() {

        assertThrows(
                NullPointerException.class,
                () -> new ReminderCandidate(
                        TENANT_ID,
                        BOOKING_ID,
                        1L,
                        null,
                        SCHEDULED_AT,
                        EXPIRES_AT,
                        null
                )
        );
    }

    @Test
    void shouldRejectNegativeRevision() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new ReminderCandidate(
                        TENANT_ID,
                        BOOKING_ID,
                        -1L,
                        NotificationChannel.EMAIL,
                        SCHEDULED_AT,
                        EXPIRES_AT,
                        null
                )
        );
    }

    @Test
    void shouldAcceptInitialRevision() {

        var candidate = new ReminderCandidate(
                TENANT_ID,
                BOOKING_ID,
                0L,
                NotificationChannel.EMAIL,
                SCHEDULED_AT,
                EXPIRES_AT,
                null
        );

        assertEquals(0L, candidate.scheduleRevision());
    }

    @Test
    void shouldRejectMissingScheduledAt() {

        assertThrows(
                NullPointerException.class,
                () -> new ReminderCandidate(
                        TENANT_ID,
                        BOOKING_ID,
                        1L,
                        NotificationChannel.EMAIL,
                        null,
                        EXPIRES_AT,
                        null
                )
        );
    }

    @Test
    void shouldRejectMissingExpiresAt() {

        assertThrows(
                NullPointerException.class,
                () -> new ReminderCandidate(
                        TENANT_ID,
                        BOOKING_ID,
                        1L,
                        NotificationChannel.EMAIL,
                        SCHEDULED_AT,
                        null,
                        null
                )
        );
    }

    @Test
    void shouldRejectExpirationEqualToScheduledAt() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new ReminderCandidate(
                        TENANT_ID,
                        BOOKING_ID,
                        1L,
                        NotificationChannel.EMAIL,
                        SCHEDULED_AT,
                        SCHEDULED_AT,
                        null
                )
        );
    }

    @Test
    void shouldRejectExpirationBeforeScheduledAt() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new ReminderCandidate(
                        TENANT_ID,
                        BOOKING_ID,
                        1L,
                        NotificationChannel.EMAIL,
                        SCHEDULED_AT,
                        SCHEDULED_AT.minusSeconds(1),
                        null
                )
        );
    }

    private ReminderCandidate candidate(
            UUID cancelledNotificationId
    ) {

        return new ReminderCandidate(
                TENANT_ID,
                BOOKING_ID,
                1L,
                NotificationChannel.EMAIL,
                SCHEDULED_AT,
                EXPIRES_AT,
                cancelledNotificationId
        );
    }
}
