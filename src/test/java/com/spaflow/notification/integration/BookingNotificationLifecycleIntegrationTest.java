package com.spaflow.notification.integration;

import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.application.usecase.CancelBookingUseCase;
import com.spaflow.booking.application.usecase.ConfirmBookingUseCase;
import com.spaflow.booking.application.usecase.RescheduleBookingUseCase;
import com.spaflow.booking.domain.model.BookingStatus;
import com.spaflow.notification.domain.model.NotificationEventType;
import com.spaflow.notification.domain.model.NotificationOutbox;
import com.spaflow.notification.domain.model.NotificationStatus;
import com.spaflow.notification.support.NotificationSecurityIntegrationTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class BookingNotificationLifecycleIntegrationTest
        extends NotificationSecurityIntegrationTestSupport {

    private static final NotificationEventType CANCELLED =
            NotificationEventType.BOOKING_CANCELLED;

    private static final NotificationEventType RESCHEDULED =
            NotificationEventType.BOOKING_RESCHEDULED;

    @Autowired
    private ConfirmBookingUseCase confirmBooking;

    @Autowired
    private CancelBookingUseCase cancelBooking;

    @Autowired
    private RescheduleBookingUseCase rescheduleBooking;

    @Autowired
    private BookingRepositoryPort bookings;

    @Test
    void shouldEnqueueConfirmationAutomatically()
            throws Exception {

        configureNotifications(
                tenantA.tenantId(),
                CONFIRMED,
                EMAIL
        );

        var booking = createPublicBooking(tenantA);

        var confirmed = confirmBooking.execute(
                tenantA.tenantId(),
                booking.bookingId(),
                managerA
        );

        assertThat(confirmed.status())
                .isEqualTo(BookingStatus.CONFIRMED);

        var notification = findNotification(
                booking.bookingId(),
                CONFIRMED,
                0L
        );

        assertThat(notification.status())
                .isEqualTo(NotificationStatus.PENDING);

        assertThat(notification.expiresAt())
                .isEqualTo(confirmed.start());

        assertThat(notification.reference().revision())
                .isZero();
    }

    @Test
    void shouldScheduleReminderWhenBookingIsConfirmed()
            throws Exception {

        configureConfirmationAndReminder();

        var booking = createPublicBooking(tenantA);

        var confirmed = confirmBooking.execute(
                tenantA.tenantId(),
                booking.bookingId(),
                managerA
        );

        var reminder = findNotification(
                booking.bookingId(),
                REMINDER,
                0L
        );

        assertThat(reminder.status())
                .isEqualTo(NotificationStatus.PENDING);

        assertThat(reminder.scheduledAt())
                .isEqualTo(
                        confirmed.start()
                                .minusSeconds(86400)
                );

        assertThat(reminder.nextAttemptAt())
                .isEqualTo(reminder.scheduledAt());

        assertThat(reminder.expiresAt())
                .isEqualTo(confirmed.start());

        assertThat(countNotifications(
                tenantA.tenantId(),
                booking.bookingId()
        )).isEqualTo(2);
    }

    @Test
    void shouldCancelObsoleteReminderWhenBookingIsCancelled()
            throws Exception {

        configureConfirmationAndReminder();

        configureNotifications(
                tenantA.tenantId(),
                CANCELLED,
                EMAIL
        );

        var booking = createPublicBooking(tenantA);

        confirmBooking.execute(
                tenantA.tenantId(),
                booking.bookingId(),
                managerA
        );

        var originalReminder = findNotification(
                booking.bookingId(),
                REMINDER,
                0L
        );

        var cancelled = cancelBooking.execute(
                tenantA.tenantId(),
                booking.bookingId(),
                managerA
        );

        assertThat(cancelled.status())
                .isEqualTo(BookingStatus.CANCELLED);

        var obsolete = outbox.findById(
                tenantA.tenantId(),
                originalReminder.id()
        ).orElseThrow();

        assertThat(obsolete.status())
                .isEqualTo(NotificationStatus.CANCELLED);

        assertThat(obsolete.lastErrorCode())
                .isEqualTo("BOOKING_REMINDER_OBSOLETE");

        assertThat(obsolete.finishedAt())
                .isNotNull();

        assertThat(obsolete.attempts())
                .isZero();

        var notification = findNotification(
                booking.bookingId(),
                CANCELLED,
                cancelled.scheduleRevision()
        );

        assertThat(notification.status())
                .isEqualTo(NotificationStatus.PENDING);
    }

    @Test
    void shouldReplaceReminderWhenBookingIsRescheduled()
            throws Exception {

        configureConfirmationAndReminder();

        configureNotifications(
                tenantA.tenantId(),
                RESCHEDULED,
                EMAIL
        );

        var booking = createPublicBooking(tenantA);

        confirmBooking.execute(
                tenantA.tenantId(),
                booking.bookingId(),
                managerA
        );

        var originalReminder = findNotification(
                booking.bookingId(),
                REMINDER,
                0L
        );

        Instant newStart = tenantA.start()
                .plusSeconds(7200);

        var updated = rescheduleBooking.execute(
                tenantA.tenantId(),
                booking.bookingId(),
                newStart,
                managerA,
                "Reagendamento de integração"
        );

        assertThat(updated.scheduleRevision())
                .isEqualTo(1L);

        assertThat(updated.start())
                .isEqualTo(newStart);

        var obsolete = outbox.findById(
                tenantA.tenantId(),
                originalReminder.id()
        ).orElseThrow();

        assertThat(obsolete.status())
                .isEqualTo(NotificationStatus.CANCELLED);

        assertThat(obsolete.lastErrorCode())
                .isEqualTo("BOOKING_REMINDER_OBSOLETE");

        var newReminder = findNotification(
                booking.bookingId(),
                REMINDER,
                1L
        );

        assertThat(newReminder.id())
                .isNotEqualTo(originalReminder.id());

        assertThat(newReminder.idempotencyKey())
                .isNotEqualTo(
                        originalReminder.idempotencyKey()
                );

        assertThat(newReminder.status())
                .isEqualTo(NotificationStatus.PENDING);

        assertThat(newReminder.scheduledAt())
                .isEqualTo(newStart.minusSeconds(86400));

        assertThat(newReminder.expiresAt())
                .isEqualTo(newStart);

        assertThat(findNotification(
                booking.bookingId(),
                RESCHEDULED,
                1L
        ).status()).isEqualTo(NotificationStatus.PENDING);
    }

    @Test
    void shouldRollbackConfirmationAndNotificationsTogether()
            throws Exception {

        configureConfirmationAndReminder();

        var booking = createPublicBooking(tenantA);

        transactions.executeWithoutResult(status -> {

            confirmBooking.execute(
                    tenantA.tenantId(),
                    booking.bookingId(),
                    managerA
            );

            assertThat(countNotifications(
                    tenantA.tenantId(),
                    booking.bookingId()
            )).isEqualTo(2);

            status.setRollbackOnly();
        });

        var persisted = bookings.findById(
                tenantA.tenantId(),
                booking.bookingId()
        ).orElseThrow();

        assertThat(persisted.status())
                .isEqualTo(
                        BookingStatus.PENDING_CONFIRMATION
                );

        assertThat(countNotifications(
                tenantA.tenantId(),
                booking.bookingId()
        )).isZero();
    }

    @Test
    void shouldRollbackCancellationAndReminderMaintenance()
            throws Exception {

        configureConfirmationAndReminder();

        configureNotifications(
                tenantA.tenantId(),
                CANCELLED,
                EMAIL
        );

        var booking = createPublicBooking(tenantA);

        confirmBooking.execute(
                tenantA.tenantId(),
                booking.bookingId(),
                managerA
        );

        var reminder = findNotification(
                booking.bookingId(),
                REMINDER,
                0L
        );

        transactions.executeWithoutResult(status -> {

            cancelBooking.execute(
                    tenantA.tenantId(),
                    booking.bookingId(),
                    managerA
            );

            assertThat(outbox.findById(
                    tenantA.tenantId(),
                    reminder.id()
            ).orElseThrow().status())
                    .isEqualTo(NotificationStatus.CANCELLED);

            assertThat(countNotifications(
                    tenantA.tenantId(),
                    booking.bookingId()
            )).isEqualTo(3);

            status.setRollbackOnly();
        });

        assertThat(bookings.findById(
                tenantA.tenantId(),
                booking.bookingId()
        ).orElseThrow().status())
                .isEqualTo(BookingStatus.CONFIRMED);

        assertThat(outbox.findById(
                tenantA.tenantId(),
                reminder.id()
        ).orElseThrow().status())
                .isEqualTo(NotificationStatus.PENDING);

        assertThat(countNotifications(
                tenantA.tenantId(),
                booking.bookingId()
        )).isEqualTo(2);
    }

    @Test
    void shouldRollbackReschedulingAndRestorePreviousReminder()
            throws Exception {

        configureConfirmationAndReminder();

        configureNotifications(
                tenantA.tenantId(),
                RESCHEDULED,
                EMAIL
        );

        var booking = createPublicBooking(tenantA);

        confirmBooking.execute(
                tenantA.tenantId(),
                booking.bookingId(),
                managerA
        );

        var originalReminder = findNotification(
                booking.bookingId(),
                REMINDER,
                0L
        );

        transactions.executeWithoutResult(status -> {

            rescheduleBooking.execute(
                    tenantA.tenantId(),
                    booking.bookingId(),
                    tenantA.start().plusSeconds(7200),
                    managerA,
                    "Teste de rollback"
            );

            assertThat(findNotification(
                    booking.bookingId(),
                    REMINDER,
                    1L
            ).status()).isEqualTo(
                    NotificationStatus.PENDING
            );

            assertThat(outbox.findById(
                    tenantA.tenantId(),
                    originalReminder.id()
            ).orElseThrow().status())
                    .isEqualTo(NotificationStatus.CANCELLED);

            status.setRollbackOnly();
        });

        var persisted = bookings.findById(
                tenantA.tenantId(),
                booking.bookingId()
        ).orElseThrow();

        assertThat(persisted.scheduleRevision())
                .isZero();

        assertThat(persisted.start())
                .isEqualTo(tenantA.start());

        var restored = outbox.findById(
                tenantA.tenantId(),
                originalReminder.id()
        ).orElseThrow();

        assertThat(restored.status())
                .isEqualTo(NotificationStatus.PENDING);

        assertThat(restored.finishedAt())
                .isNull();

        assertThat(restored.lastErrorCode())
                .isNull();

        assertThat(countNotifications(
                tenantA.tenantId(),
                booking.bookingId()
        )).isEqualTo(2);
    }

    private void configureConfirmationAndReminder() {

        configureNotifications(
                tenantA.tenantId(),
                CONFIRMED,
                EMAIL
        );

        configureNotifications(
                tenantA.tenantId(),
                REMINDER,
                EMAIL
        );
    }

    private NotificationOutbox findNotification(
            UUID bookingId,
            NotificationEventType event,
            long revision
    ) {

        UUID id = jdbc.queryForObject(
                """
                        SELECT id
                        FROM notification_outbox
                        WHERE tenant_id = ?
                          AND reference_type = 'BOOKING'
                          AND reference_id = ?
                          AND reference_revision = ?
                          AND event_type = ?
                          AND channel = 'EMAIL'
                        """,
                UUID.class,
                tenantA.tenantId(),
                bookingId,
                revision,
                event.name()
        );

        return outbox.findById(
                tenantA.tenantId(),
                id
        ).orElseThrow();
    }
}
