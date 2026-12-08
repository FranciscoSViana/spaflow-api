package com.spaflow.notification.integration;

import com.spaflow.booking.application.usecase.ConfirmBookingUseCase;
import com.spaflow.notification.application.port.in.NotificationPreferenceUseCase;
import com.spaflow.notification.application.port.out.BookingReminderReconciliationPort;
import com.spaflow.notification.application.port.out.BookingReminderReconciliationPort.ReminderCandidate;
import com.spaflow.notification.application.service.BookingReminderReconciliationService;
import com.spaflow.notification.domain.model.NotificationPreference;
import com.spaflow.notification.domain.model.NotificationStatus;
import com.spaflow.notification.support.NotificationSecurityIntegrationTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class BookingReminderReconciliationIntegrationTest
        extends NotificationSecurityIntegrationTestSupport {

    @Autowired
    private BookingReminderReconciliationPort candidates;

    @Autowired
    private BookingReminderReconciliationService reconciliation;

    @Autowired
    private ConfirmBookingUseCase confirmBooking;

    @Test
    void shouldFindConfirmedBookingWithoutReminder()
            throws Exception {

        UUID bookingId = createConfirmedBookingWithoutReminder();

        configureNotifications(
                tenantA.tenantId(),
                REMINDER,
                EMAIL
        );

        List<ReminderCandidate> result =
                findCandidates(tenantA.tenantId());

        assertThat(result).hasSize(1);

        ReminderCandidate candidate = result.getFirst();

        assertThat(candidate.tenantId())
                .isEqualTo(tenantA.tenantId());

        assertThat(candidate.bookingId())
                .isEqualTo(bookingId);

        assertThat(candidate.scheduleRevision())
                .isZero();

        assertThat(candidate.channel())
                .isEqualTo(EMAIL);

        assertThat(candidate.scheduledAt())
                .isEqualTo(
                        tenantA.start().minusSeconds(86400)
                );

        assertThat(candidate.expiresAt())
                .isEqualTo(tenantA.start());

        assertThat(candidate.requiresReactivation())
                .isFalse();
    }

    @Test
    void shouldCreateMissingReminder()
            throws Exception {

        UUID bookingId = createConfirmedBookingWithoutReminder();

        configureNotifications(
                tenantA.tenantId(),
                REMINDER,
                EMAIL
        );

        ReminderCandidate candidate =
                findSingleCandidate(tenantA.tenantId());

        assertThat(reconciliation.reconcile(candidate))
                .isEqualTo(
                        BookingReminderReconciliationService
                                .Outcome.ENQUEUED
                );

        UUID notificationId = findReminderId(
                tenantA.tenantId(),
                bookingId
        );

        var notification = outbox.findById(
                tenantA.tenantId(),
                notificationId
        ).orElseThrow();

        assertThat(notification.status())
                .isEqualTo(NotificationStatus.PENDING);

        assertThat(notification.eventType())
                .isEqualTo(REMINDER);

        assertThat(notification.attempts())
                .isZero();

        assertThat(notification.reference().id())
                .isEqualTo(bookingId);

        assertThat(notification.scheduledAt())
                .isEqualTo(candidate.scheduledAt());

        assertThat(notification.expiresAt())
                .isEqualTo(candidate.expiresAt());

        assertThat(notification.payload())
                .isNotNull();

        assertThat(
                findCandidates(tenantA.tenantId())
        ).isEmpty();
    }

    @Test
    void shouldNotDuplicateReconciledReminder()
            throws Exception {

        UUID bookingId = createConfirmedBookingWithoutReminder();

        configureNotifications(
                tenantA.tenantId(),
                REMINDER,
                EMAIL
        );

        ReminderCandidate candidate =
                findSingleCandidate(tenantA.tenantId());

        assertThat(reconciliation.reconcile(candidate))
                .isEqualTo(
                        BookingReminderReconciliationService
                                .Outcome.ENQUEUED
                );

        UUID originalId = findReminderId(
                tenantA.tenantId(),
                bookingId
        );

        assertThat(reconciliation.reconcile(candidate))
                .isEqualTo(
                        BookingReminderReconciliationService
                                .Outcome.ALREADY_EXISTS
                );

        assertThat(
                countReminders(
                        tenantA.tenantId(),
                        bookingId
                )
        ).isEqualTo(1);

        assertThat(
                findReminderId(
                        tenantA.tenantId(),
                        bookingId
                )
        ).isEqualTo(originalId);
    }

    @Test
    void shouldNotFindPendingConfirmationBooking()
            throws Exception {

        configureNotifications(
                tenantA.tenantId(),
                REMINDER,
                EMAIL
        );

        createPublicBooking(tenantA);

        assertThat(
                findCandidates(tenantA.tenantId())
        ).isEmpty();
    }

    @Test
    void shouldNotFindCandidatesWhenPreferenceIsDisabled()
            throws Exception {

        createConfirmedBookingWithoutReminder();

        configurePreference(
                tenantA.tenantId(),
                REMINDER,
                EMAIL,
                false
        );

        configureTemplate(
                tenantA.tenantId(),
                REMINDER,
                EMAIL
        );

        assertThat(
                findCandidates(tenantA.tenantId())
        ).isEmpty();
    }

    @Test
    void shouldNotFindCandidatesWithoutActiveTemplate()
            throws Exception {

        createConfirmedBookingWithoutReminder();

        configurePreference(
                tenantA.tenantId(),
                REMINDER,
                EMAIL,
                true
        );

        assertThat(
                findCandidates(tenantA.tenantId())
        ).isEmpty();
    }

    @Test
    void shouldIsolateReconciliationCandidatesByTenant()
            throws Exception {

        UUID bookingId = createConfirmedBookingWithoutReminder();

        configureNotifications(
                tenantA.tenantId(),
                REMINDER,
                EMAIL
        );

        configureNotifications(
                tenantB.tenantId(),
                REMINDER,
                EMAIL
        );

        assertThat(
                findCandidates(tenantA.tenantId())
        )
                .hasSize(1)
                .allSatisfy(candidate -> {

                    assertThat(candidate.tenantId())
                            .isEqualTo(tenantA.tenantId());

                    assertThat(candidate.bookingId())
                            .isEqualTo(bookingId);
                });

        assertThat(
                findCandidates(tenantB.tenantId())
        ).isEmpty();
    }

    @Test
    void shouldRejectCandidateFromAnotherTenant()
            throws Exception {

        UUID bookingId = createConfirmedBookingWithoutReminder();

        configureNotifications(
                tenantA.tenantId(),
                REMINDER,
                EMAIL
        );

        configureNotifications(
                tenantB.tenantId(),
                REMINDER,
                EMAIL
        );

        ReminderCandidate original =
                findSingleCandidate(tenantA.tenantId());

        ReminderCandidate invalid =
                new ReminderCandidate(
                        tenantB.tenantId(),
                        original.bookingId(),
                        original.scheduleRevision(),
                        original.channel(),
                        original.scheduledAt(),
                        original.expiresAt(),
                        null
                );

        assertThat(reconciliation.reconcile(invalid))
                .isEqualTo(
                        BookingReminderReconciliationService
                                .Outcome.INELIGIBLE
                );

        assertThat(
                countReminders(
                        tenantA.tenantId(),
                        bookingId
                )
        ).isZero();

        assertThat(
                countReminders(
                        tenantB.tenantId(),
                        bookingId
                )
        ).isZero();
    }

    @Test
    void shouldReactivateReminderAfterPreferenceIsEnabled()
            throws Exception {

        NotificationPreference preference =
                configurePreference(
                        tenantA.tenantId(),
                        REMINDER,
                        EMAIL,
                        true
                );

        configureTemplate(
                tenantA.tenantId(),
                REMINDER,
                EMAIL
        );

        UUID bookingId = createConfirmedBooking();

        UUID notificationId = findReminderId(
                tenantA.tenantId(),
                bookingId
        );

        NotificationPreference disabled =
                updatePreference(preference, false);

        var cancelled = outbox.findById(
                tenantA.tenantId(),
                notificationId
        ).orElseThrow();

        assertThat(cancelled.status())
                .isEqualTo(NotificationStatus.CANCELLED);

        assertThat(cancelled.lastErrorCode())
                .isEqualTo("REMINDER_PREFERENCE_DISABLED");

        assertThat(cancelled.attempts())
                .isZero();

        assertThat(
                findCandidates(tenantA.tenantId())
        ).isEmpty();

        updatePreference(disabled, true);

        ReminderCandidate candidate =
                findSingleCandidate(tenantA.tenantId());

        assertThat(candidate.requiresReactivation())
                .isTrue();

        assertThat(candidate.cancelledNotificationId())
                .isEqualTo(notificationId);

        assertThat(reconciliation.reconcile(candidate))
                .isEqualTo(
                        BookingReminderReconciliationService
                                .Outcome.REACTIVATED
                );

        var reactivated = outbox.findById(
                tenantA.tenantId(),
                notificationId
        ).orElseThrow();

        assertThat(reactivated.status())
                .isEqualTo(NotificationStatus.PENDING);

        assertThat(reactivated.attempts())
                .isZero();

        assertThat(reactivated.finishedAt())
                .isNull();

        assertThat(reactivated.lastErrorCode())
                .isNull();

        assertThat(reactivated.claimToken())
                .isNull();

        assertThat(reactivated.idempotencyKey())
                .isEqualTo(cancelled.idempotencyKey());

        assertThat(reactivated.createdAt())
                .isEqualTo(cancelled.createdAt());

        assertThat(
                countReminders(
                        tenantA.tenantId(),
                        bookingId
                )
        ).isEqualTo(1);

        assertThat(
                countReconciliationHistory(
                        tenantA.tenantId(),
                        notificationId
                )
        ).isEqualTo(1);

        var history = jdbc.queryForMap(
                """
                        SELECT
                            previous_status,
                            previous_error_code,
                            previous_scheduled_at,
                            previous_finished_at,
                            new_scheduled_at,
                            occurred_at
                        FROM notification_reconciliation_history
                        WHERE tenant_id = ?
                          AND notification_id = ?
                        """,
                tenantA.tenantId(),
                notificationId
        );

        assertThat(history.get("previous_status"))
                .isEqualTo("CANCELLED");

        assertThat(history.get("previous_error_code"))
                .isEqualTo("REMINDER_PREFERENCE_DISABLED");

        assertThat(history.get("previous_finished_at"))
                .isNotNull();

        assertThat(history.get("occurred_at"))
                .isNotNull();

        assertThat(
                findCandidates(tenantA.tenantId())
        ).isEmpty();
    }

    @Test
    void shouldNotReactivateSameReminderTwice()
            throws Exception {

        NotificationPreference preference =
                configurePreference(
                        tenantA.tenantId(),
                        REMINDER,
                        EMAIL,
                        true
                );

        configureTemplate(
                tenantA.tenantId(),
                REMINDER,
                EMAIL
        );

        UUID bookingId = createConfirmedBooking();

        UUID notificationId = findReminderId(
                tenantA.tenantId(),
                bookingId
        );

        NotificationPreference disabled =
                updatePreference(preference, false);

        updatePreference(disabled, true);

        ReminderCandidate candidate =
                findSingleCandidate(tenantA.tenantId());

        assertThat(reconciliation.reconcile(candidate))
                .isEqualTo(
                        BookingReminderReconciliationService
                                .Outcome.REACTIVATED
                );

        assertThat(reconciliation.reconcile(candidate))
                .isEqualTo(
                        BookingReminderReconciliationService
                                .Outcome.ALREADY_EXISTS
                );

        assertThat(
                countReminders(
                        tenantA.tenantId(),
                        bookingId
                )
        ).isEqualTo(1);

        assertThat(
                countReconciliationHistory(
                        tenantA.tenantId(),
                        notificationId
                )
        ).isEqualTo(1);
    }

    @Test
    void shouldCreateOnlyOneReminderDuringConcurrentReconciliation()
            throws Exception {

        UUID bookingId = createConfirmedBookingWithoutReminder();

        configureNotifications(
                tenantA.tenantId(),
                REMINDER,
                EMAIL
        );

        ReminderCandidate candidate =
                findSingleCandidate(tenantA.tenantId());

        List<BookingReminderReconciliationService.Outcome> outcomes =
                reconcileConcurrently(candidate);

        assertThat(outcomes)
                .containsExactlyInAnyOrder(
                        BookingReminderReconciliationService
                                .Outcome.ENQUEUED,
                        BookingReminderReconciliationService
                                .Outcome.ALREADY_EXISTS
                );

        assertThat(
                countReminders(
                        tenantA.tenantId(),
                        bookingId
                )
        ).isEqualTo(1);
    }

    @Test
    void shouldReactivateOnlyOnceDuringConcurrentReconciliation()
            throws Exception {

        NotificationPreference preference =
                configurePreference(
                        tenantA.tenantId(),
                        REMINDER,
                        EMAIL,
                        true
                );

        configureTemplate(
                tenantA.tenantId(),
                REMINDER,
                EMAIL
        );

        UUID bookingId = createConfirmedBooking();

        UUID notificationId = findReminderId(
                tenantA.tenantId(),
                bookingId
        );

        NotificationPreference disabled =
                updatePreference(preference, false);

        updatePreference(disabled, true);

        ReminderCandidate candidate =
                findSingleCandidate(tenantA.tenantId());

        List<BookingReminderReconciliationService.Outcome> outcomes =
                reconcileConcurrently(candidate);

        assertThat(outcomes)
                .containsExactlyInAnyOrder(
                        BookingReminderReconciliationService
                                .Outcome.REACTIVATED,
                        BookingReminderReconciliationService
                                .Outcome.ALREADY_EXISTS
                );

        assertThat(
                countReminders(
                        tenantA.tenantId(),
                        bookingId
                )
        ).isEqualTo(1);

        assertThat(
                countReconciliationHistory(
                        tenantA.tenantId(),
                        notificationId
                )
        ).isEqualTo(1);

        assertThat(
                outbox.findById(
                        tenantA.tenantId(),
                        notificationId
                ).orElseThrow().status()
        ).isEqualTo(NotificationStatus.PENDING);
    }

    private UUID createConfirmedBookingWithoutReminder()
            throws Exception {

        UUID bookingId = createConfirmedBooking();

        assertThat(
                countReminders(
                        tenantA.tenantId(),
                        bookingId
                )
        ).isZero();

        return bookingId;
    }

    private UUID createConfirmedBooking()
            throws Exception {

        PublicBookingFixture booking =
                createPublicBooking(tenantA);

        var confirmed = confirmBooking.execute(
                tenantA.tenantId(),
                booking.bookingId(),
                managerA
        );

        assertThat(confirmed.status().name())
                .isEqualTo("CONFIRMED");

        return booking.bookingId();
    }

    private NotificationPreference updatePreference(
            NotificationPreference current,
            boolean enabled
    ) {

        return preferences.save(
                new NotificationPreferenceUseCase
                        .SavePreferenceCommand(
                        current.tenantId(),
                        current.eventType(),
                        current.channel(),
                        enabled,
                        current.reminderOffsetMinutes(),
                        current.version()
                )
        );
    }

    private List<ReminderCandidate> findCandidates(
            UUID tenantId
    ) {

        return candidates.findCandidates(
                tenantId,
                EMAIL,
                databaseNow(),
                50
        );
    }

    private ReminderCandidate findSingleCandidate(
            UUID tenantId
    ) {

        List<ReminderCandidate> result =
                findCandidates(tenantId);

        assertThat(result).hasSize(1);

        return result.getFirst();
    }

    private UUID findReminderId(
            UUID tenantId,
            UUID bookingId
    ) {

        return jdbc.queryForObject(
                """
                        SELECT id
                        FROM notification_outbox
                        WHERE tenant_id = ?
                          AND event_type = 'BOOKING_REMINDER'
                          AND channel = 'EMAIL'
                          AND reference_type = 'BOOKING'
                          AND reference_id = ?
                        """,
                UUID.class,
                tenantId,
                bookingId
        );
    }

    private long countReminders(
            UUID tenantId,
            UUID bookingId
    ) {

        Long count = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM notification_outbox
                        WHERE tenant_id = ?
                          AND event_type = 'BOOKING_REMINDER'
                          AND channel = 'EMAIL'
                          AND reference_type = 'BOOKING'
                          AND reference_id = ?
                        """,
                Long.class,
                tenantId,
                bookingId
        );

        return count == null ? 0L : count;
    }

    private long countReconciliationHistory(
            UUID tenantId,
            UUID notificationId
    ) {

        Long count = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM notification_reconciliation_history
                        WHERE tenant_id = ?
                          AND notification_id = ?
                        """,
                Long.class,
                tenantId,
                notificationId
        );

        return count == null ? 0L : count;
    }

    private List<BookingReminderReconciliationService.Outcome>
    reconcileConcurrently(
            ReminderCandidate candidate
    ) throws Exception {

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        CountDownLatch ready =
                new CountDownLatch(2);

        CountDownLatch start =
                new CountDownLatch(1);

        try {

            var first = executor.submit(() -> {

                ready.countDown();

                if (!start.await(10, TimeUnit.SECONDS)) {

                    throw new IllegalStateException(
                            "Timeout aguardando início da reconciliação."
                    );
                }

                return reconciliation.reconcile(candidate);
            });

            var second = executor.submit(() -> {

                ready.countDown();

                if (!start.await(10, TimeUnit.SECONDS)) {

                    throw new IllegalStateException(
                            "Timeout aguardando início da reconciliação."
                    );
                }

                return reconciliation.reconcile(candidate);
            });

            assertThat(
                    ready.await(10, TimeUnit.SECONDS)
            ).isTrue();

            start.countDown();

            return List.of(
                    first.get(30, TimeUnit.SECONDS),
                    second.get(30, TimeUnit.SECONDS)
            );

        } finally {

            start.countDown();

            executor.shutdownNow();

            assertThat(
                    executor.awaitTermination(
                            10,
                            TimeUnit.SECONDS
                    )
            ).isTrue();
        }
    }
}
