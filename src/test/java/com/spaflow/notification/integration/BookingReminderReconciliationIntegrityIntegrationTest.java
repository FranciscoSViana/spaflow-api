package com.spaflow.notification.integration;

import com.spaflow.booking.application.usecase.CancelBookingUseCase;
import com.spaflow.booking.application.usecase.ConfirmBookingUseCase;
import com.spaflow.booking.application.usecase.RescheduleBookingUseCase;
import com.spaflow.notification.application.port.in.NotificationPreferenceUseCase;
import com.spaflow.notification.application.port.out.BookingReminderReconciliationPort;
import com.spaflow.notification.application.port.out.BookingReminderReconciliationPort.ReminderCandidate;
import com.spaflow.notification.application.service.BookingReminderReconciliationService;
import com.spaflow.notification.domain.model.NotificationPreference;
import com.spaflow.notification.domain.model.NotificationStatus;
import com.spaflow.notification.support.NotificationSecurityIntegrationTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BookingReminderReconciliationIntegrityIntegrationTest
        extends NotificationSecurityIntegrationTestSupport {

    @Autowired
    private BookingReminderReconciliationPort candidates;

    @Autowired
    private BookingReminderReconciliationService reconciliation;

    @Autowired
    private ConfirmBookingUseCase confirmBooking;

    @Autowired
    private CancelBookingUseCase cancelBooking;

    @Autowired
    private RescheduleBookingUseCase rescheduleBooking;

    @Test
    void shouldRejectCandidateAfterBookingCancellation()
            throws Exception {

        UUID bookingId = createConfirmedBooking();

        configureNotifications(
                tenantA.tenantId(),
                REMINDER,
                EMAIL
        );

        ReminderCandidate candidate = findCandidate();

        cancelBooking.execute(
                tenantA.tenantId(),
                bookingId,
                managerA
        );

        assertThat(reconciliation.reconcile(candidate))
                .isEqualTo(
                        BookingReminderReconciliationService
                                .Outcome.INELIGIBLE
                );

        assertThat(countNotifications(
                tenantA.tenantId(),
                bookingId
        )).isZero();

        assertThat(candidates.findCandidates(
                tenantA.tenantId(),
                EMAIL,
                databaseNow(),
                50
        )).isEmpty();
    }

    @Test
    void shouldRejectCandidateFromPreviousScheduleRevision()
            throws Exception {

        UUID bookingId = createConfirmedBooking();

        configureNotifications(
                tenantA.tenantId(),
                REMINDER,
                EMAIL
        );

        ReminderCandidate candidate = findCandidate();

        var rescheduled = rescheduleBooking.execute(
                tenantA.tenantId(),
                bookingId,
                tenantA.start().plusSeconds(7200),
                managerA,
                "Revisão de integração"
        );

        assertThat(rescheduled.scheduleRevision())
                .isEqualTo(1L);

        assertThat(reconciliation.reconcile(candidate))
                .isEqualTo(
                        BookingReminderReconciliationService
                                .Outcome.INELIGIBLE
                );

        Long previousRevision = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM notification_outbox
                        WHERE tenant_id = ?
                          AND reference_type = 'BOOKING'
                          AND reference_id = ?
                          AND event_type = 'BOOKING_REMINDER'
                          AND reference_revision = 0
                        """,
                Long.class,
                tenantA.tenantId(),
                bookingId
        );

        assertThat(previousRevision).isZero();

        Long currentRevision = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM notification_outbox
                        WHERE tenant_id = ?
                          AND reference_type = 'BOOKING'
                          AND reference_id = ?
                          AND event_type = 'BOOKING_REMINDER'
                          AND reference_revision = 1
                          AND status = 'PENDING'
                        """,
                Long.class,
                tenantA.tenantId(),
                bookingId
        );

        assertThat(currentRevision).isEqualTo(1L);
    }

    @Test
    void shouldRejectCandidateAfterPreferenceIsDisabled()
            throws Exception {

        UUID bookingId = createConfirmedBooking();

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

        ReminderCandidate candidate = findCandidate();

        updatePreference(preference, false);

        assertThat(reconciliation.reconcile(candidate))
                .isEqualTo(
                        BookingReminderReconciliationService
                                .Outcome.DISABLED
                );

        assertThat(countNotifications(
                tenantA.tenantId(),
                bookingId
        )).isZero();
    }

    @Test
    void shouldRollbackReactivationWhenHistoryPersistenceFails()
            throws Exception {

        ReactivationFixture fixture =
                createReactivationFixture();

        var original = outbox.findById(
                tenantA.tenantId(),
                fixture.notificationId()
        ).orElseThrow();

        String constraint =
                "test_reconciliation_" +
                        UUID.randomUUID()
                                .toString()
                                .replace("-", "");

        jdbc.execute(
                """
                        ALTER TABLE notification_reconciliation_history
                        ADD CONSTRAINT %s
                        CHECK (tenant_id <> '%s'::uuid)
                        NOT VALID
                        """.formatted(
                        constraint,
                        tenantA.tenantId()
                )
        );

        try {

            assertThatThrownBy(() ->
                    reconciliation.reconcile(
                            fixture.candidate()
                    )
            )
                    .isInstanceOf(
                            DataIntegrityViolationException.class
                    )
                    .hasStackTraceContaining(constraint);

            var persisted = outbox.findById(
                    tenantA.tenantId(),
                    fixture.notificationId()
            ).orElseThrow();

            assertThat(persisted)
                    .usingRecursiveComparison()
                    .isEqualTo(original);

            assertThat(persisted.status())
                    .isEqualTo(NotificationStatus.CANCELLED);

            assertThat(countHistory(
                    fixture.notificationId()
            )).isZero();

        } finally {

            jdbc.execute(
                    """
                            ALTER TABLE notification_reconciliation_history
                            DROP CONSTRAINT IF EXISTS %s
                            """.formatted(constraint)
            );
        }

        assertThat(reconciliation.reconcile(
                fixture.candidate()
        )).isEqualTo(
                BookingReminderReconciliationService
                        .Outcome.REACTIVATED
        );

        assertThat(outbox.findById(
                tenantA.tenantId(),
                fixture.notificationId()
        ).orElseThrow().status())
                .isEqualTo(NotificationStatus.PENDING);

        assertThat(countHistory(
                fixture.notificationId()
        )).isEqualTo(1L);
    }

    @Test
    void shouldPreserveNotificationIdentityDuringReactivation()
            throws Exception {

        ReactivationFixture fixture =
                createReactivationFixture();

        var original = outbox.findById(
                tenantA.tenantId(),
                fixture.notificationId()
        ).orElseThrow();

        assertThat(reconciliation.reconcile(
                fixture.candidate()
        )).isEqualTo(
                BookingReminderReconciliationService
                        .Outcome.REACTIVATED
        );

        var updated = outbox.findById(
                tenantA.tenantId(),
                fixture.notificationId()
        ).orElseThrow();

        assertThat(updated.id())
                .isEqualTo(original.id());

        assertThat(updated.tenantId())
                .isEqualTo(original.tenantId());

        assertThat(updated.reference())
                .isEqualTo(original.reference());

        assertThat(updated.idempotencyKey())
                .isEqualTo(original.idempotencyKey());

        assertThat(updated.createdAt())
                .isEqualTo(original.createdAt());

        assertThat(updated.attempts()).isZero();

        assertThat(updated.claimToken()).isNull();

        assertThat(updated.lockedUntil()).isNull();

        assertThat(updated.finishedAt()).isNull();

        assertThat(updated.lastErrorCode()).isNull();

        assertThat(updated.status())
                .isEqualTo(NotificationStatus.PENDING);

        assertThat(countHistory(
                fixture.notificationId()
        )).isEqualTo(1L);
    }

    private UUID createConfirmedBooking()
            throws Exception {

        var booking = createPublicBooking(tenantA);

        confirmBooking.execute(
                tenantA.tenantId(),
                booking.bookingId(),
                managerA
        );

        return booking.bookingId();
    }

    private ReactivationFixture createReactivationFixture()
            throws Exception {

        NotificationPreference enabled =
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

        UUID notificationId = jdbc.queryForObject(
                """
                        SELECT id
                        FROM notification_outbox
                        WHERE tenant_id = ?
                          AND reference_type = 'BOOKING'
                          AND reference_id = ?
                          AND event_type = 'BOOKING_REMINDER'
                          AND channel = 'EMAIL'
                        """,
                UUID.class,
                tenantA.tenantId(),
                bookingId
        );

        NotificationPreference disabled =
                updatePreference(enabled, false);

        updatePreference(disabled, true);

        ReminderCandidate candidate = findCandidate();

        assertThat(candidate.requiresReactivation())
                .isTrue();

        assertThat(candidate.cancelledNotificationId())
                .isEqualTo(notificationId);

        return new ReactivationFixture(
                notificationId,
                candidate
        );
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

    private ReminderCandidate findCandidate() {

        var result = candidates.findCandidates(
                tenantA.tenantId(),
                EMAIL,
                databaseNow(),
                50
        );

        assertThat(result).hasSize(1);

        return result.getFirst();
    }

    private long countHistory(UUID notificationId) {

        Long count = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM notification_reconciliation_history
                        WHERE tenant_id = ?
                          AND notification_id = ?
                        """,
                Long.class,
                tenantA.tenantId(),
                notificationId
        );

        return count == null ? 0L : count;
    }

    private record ReactivationFixture(
            UUID notificationId,
            ReminderCandidate candidate
    ) {
    }
}
