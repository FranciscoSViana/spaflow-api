package com.spaflow.notification.integration;

import com.spaflow.booking.application.usecase.CancelBookingUseCase;
import com.spaflow.booking.application.usecase.ConfirmBookingUseCase;
import com.spaflow.notification.application.config.NotificationWorkerProperties;
import com.spaflow.notification.application.port.out.*;
import com.spaflow.notification.application.service.NotificationWorker;
import com.spaflow.notification.domain.model.NotificationMessage;
import com.spaflow.notification.domain.model.NotificationOutbox;
import com.spaflow.notification.domain.model.NotificationStatus;
import com.spaflow.notification.support.NotificationSecurityIntegrationTestSupport;
import com.spaflow.shared.application.port.out.DatabaseTimePort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class NotificationWorkerIntegrationTest
        extends NotificationSecurityIntegrationTestSupport {

    @Autowired
    private NotificationDispatchPort dispatch;

    @Autowired
    private NotificationEligibilityPort eligibility;

    @Autowired
    private NotificationPayloadCryptoPort crypto;

    @Autowired
    private DatabaseTimePort databaseTime;

    @Autowired
    private ConfirmBookingUseCase confirmBooking;

    @Autowired
    private CancelBookingUseCase cancelBooking;

    private NotificationDeliveryPort delivery;

    private NotificationWorker worker;

    @BeforeEach
    void initializeWorker() {

        delivery = mock(
                NotificationDeliveryPort.class
        );

        worker = new NotificationWorker(
                dispatch,
                eligibility,
                crypto,
                delivery,
                databaseTime,
                new NotificationWorkerProperties(
                        true,
                        Duration.ofSeconds(5),
                        Duration.ofSeconds(60),
                        100
                )
        );
    }

    @Test
    void shouldProcessNotificationAndPersistSuccessfulAttempt()
            throws Exception {

        WorkerFixture fixture =
                createConfirmedBookingNotification();

        worker.runCycle();

        var persisted = load(fixture);

        assertThat(persisted.status())
                .isEqualTo(NotificationStatus.SENT);

        assertThat(persisted.attempts())
                .isEqualTo(1);

        assertThat(persisted.sentAt()).isNotNull();

        assertThat(persisted.finishedAt())
                .isEqualTo(persisted.sentAt());

        assertThat(persisted.claimToken()).isNull();

        assertThat(persisted.lockedUntil()).isNull();

        ArgumentCaptor<NotificationMessage> message =
                ArgumentCaptor.forClass(
                        NotificationMessage.class
                );

        verify(delivery, times(1)).send(
                eq(fixture.tenantId()),
                eq(fixture.notificationId()),
                message.capture()
        );

        assertThat(message.getValue().channel())
                .isEqualTo(EMAIL);

        assertThat(message.getValue().destination())
                .isEqualTo(fixture.email());

        assertThat(message.getValue().body())
                .contains("Cliente Teste")
                .doesNotContain("{{customerName}}");

        assertThat(countAttempts(fixture))
                .isEqualTo(1L);

        assertAttemptOutcome(
                fixture,
                1,
                "SENT"
        );
    }

    @Test
    void shouldNotSendCompletedNotificationAgain()
            throws Exception {

        WorkerFixture fixture =
                createConfirmedBookingNotification();

        worker.runCycle();

        worker.runCycle();

        worker.runCycle();

        assertThat(load(fixture).status())
                .isEqualTo(NotificationStatus.SENT);

        verify(delivery, times(1)).send(
                eq(fixture.tenantId()),
                eq(fixture.notificationId()),
                any(NotificationMessage.class)
        );

        assertThat(countAttempts(fixture))
                .isEqualTo(1L);
    }

    @Test
    void shouldExecuteExternalDeliveryOutsideDatabaseTransaction()
            throws Exception {

        WorkerFixture fixture =
                createConfirmedBookingNotification();

        doAnswer(invocation -> {

            assertThat(
                    TransactionSynchronizationManager
                            .isActualTransactionActive()
            ).isFalse();

            assertThat(load(fixture).status())
                    .isEqualTo(
                            NotificationStatus.PROCESSING
                    );

            return null;

        }).when(delivery).send(
                eq(fixture.tenantId()),
                eq(fixture.notificationId()),
                any(NotificationMessage.class)
        );

        worker.runCycle();

        assertThat(load(fixture).status())
                .isEqualTo(NotificationStatus.SENT);

        assertThat(countAttempts(fixture))
                .isEqualTo(1L);
    }

    @Test
    void shouldScheduleRetryWhenProviderIsTemporarilyUnavailable()
            throws Exception {

        WorkerFixture fixture =
                createConfirmedBookingNotification();

        doThrow(
                NotificationDeliveryException
                        .retryableFailure(
                                "PROVIDER_UNAVAILABLE",
                                Duration.ofMinutes(5)
                        )
        ).when(delivery).send(
                eq(fixture.tenantId()),
                eq(fixture.notificationId()),
                any(NotificationMessage.class)
        );

        worker.runCycle();

        var persisted = load(fixture);

        assertThat(persisted.status())
                .isEqualTo(NotificationStatus.RETRY);

        assertThat(persisted.attempts())
                .isEqualTo(1);

        assertThat(persisted.lastErrorCode())
                .isEqualTo("PROVIDER_UNAVAILABLE");

        assertThat(persisted.nextAttemptAt())
                .isEqualTo(
                        persisted.updatedAt()
                                .plusSeconds(300)
                );

        assertThat(persisted.claimToken()).isNull();

        assertThat(persisted.lockedUntil()).isNull();

        assertThat(persisted.finishedAt()).isNull();

        assertAttemptOutcome(
                fixture,
                1,
                "RETRYABLE_FAILURE"
        );

        worker.runCycle();

        verify(delivery, times(1)).send(
                eq(fixture.tenantId()),
                eq(fixture.notificationId()),
                any(NotificationMessage.class)
        );

        assertThat(countAttempts(fixture))
                .isEqualTo(1L);
    }

    @Test
    void shouldMarkNotificationAsFailedWhenProviderRejectsDestination()
            throws Exception {

        WorkerFixture fixture =
                createConfirmedBookingNotification();

        doThrow(
                NotificationDeliveryException
                        .permanentFailure(
                                "INVALID_DESTINATION"
                        )
        ).when(delivery).send(
                eq(fixture.tenantId()),
                eq(fixture.notificationId()),
                any(NotificationMessage.class)
        );

        worker.runCycle();

        var persisted = load(fixture);

        assertThat(persisted.status())
                .isEqualTo(NotificationStatus.FAILED);

        assertThat(persisted.lastErrorCode())
                .isEqualTo("INVALID_DESTINATION");

        assertThat(persisted.finishedAt()).isNotNull();

        assertThat(persisted.sentAt()).isNull();

        assertThat(persisted.claimToken()).isNull();

        assertThat(persisted.attempts())
                .isEqualTo(1);

        assertAttemptOutcome(
                fixture,
                1,
                "PERMANENT_FAILURE"
        );

        worker.runCycle();

        verify(delivery, times(1)).send(
                eq(fixture.tenantId()),
                eq(fixture.notificationId()),
                any(NotificationMessage.class)
        );
    }

    @Test
    void shouldCancelConfirmationNotificationWhenBookingWasCancelled()
            throws Exception {

        WorkerFixture fixture =
                createConfirmedBookingNotification();

        cancelBooking.execute(
                fixture.tenantId(),
                fixture.bookingId(),
                managerA
        );

        worker.runCycle();

        var persisted = load(fixture);

        assertThat(persisted.status())
                .isEqualTo(NotificationStatus.CANCELLED);

        assertThat(persisted.lastErrorCode())
                .isEqualTo("NOTIFICATION_NOT_ELIGIBLE");

        assertThat(persisted.finishedAt()).isNotNull();

        assertThat(persisted.sentAt()).isNull();

        assertAttemptOutcome(
                fixture,
                1,
                "CANCELLED"
        );

        verifyNoInteractions(delivery);
    }

    @Test
    void shouldRecoverExpiredLeaseWithoutSendingImmediately()
            throws Exception {

        WorkerFixture fixture =
                createConfirmedBookingNotification();

        var claimed = dispatch.claim(
                        100,
                        Duration.ofSeconds(60)
                )
                .stream()
                .filter(item ->
                        item.id().equals(
                                fixture.notificationId()
                        )
                )
                .findFirst()
                .orElseThrow();

        assertThat(claimed.status())
                .isEqualTo(NotificationStatus.PROCESSING);

        int affected = jdbc.update(
                """
                        UPDATE notification_outbox
                        SET locked_until = updated_at
                                           + INTERVAL '1 microsecond'
                        WHERE tenant_id = ?
                          AND id = ?
                          AND status = 'PROCESSING'
                        """,
                fixture.tenantId(),
                fixture.notificationId()
        );

        assertThat(affected).isEqualTo(1);

        worker.runCycle();

        var persisted = load(fixture);

        assertThat(persisted.status())
                .isEqualTo(NotificationStatus.RETRY);

        assertThat(persisted.lastErrorCode())
                .isEqualTo("LEASE_EXPIRED");

        assertThat(persisted.claimToken()).isNull();

        assertThat(persisted.lockedUntil()).isNull();

        assertThat(persisted.attempts())
                .isEqualTo(1);

        assertThat(persisted.nextAttemptAt())
                .isAfter(persisted.updatedAt());

        assertAttemptOutcome(
                fixture,
                1,
                "LEASE_EXPIRED"
        );

        verifyNoInteractions(delivery);
    }

    private WorkerFixture createConfirmedBookingNotification()
            throws Exception {

        configureNotifications(
                tenantA.tenantId(),
                CONFIRMED,
                EMAIL
        );

        PublicBookingFixture booking =
                createPublicBooking(tenantA);

        var confirmed = confirmBooking.execute(
                tenantA.tenantId(),
                booking.bookingId(),
                managerA
        );

        assertThat(confirmed.status().name())
                .isEqualTo("CONFIRMED");

        UUID notificationId = jdbc.queryForObject(
                """
                        SELECT id
                        FROM notification_outbox
                        WHERE tenant_id = ?
                          AND reference_type = 'BOOKING'
                          AND reference_id = ?
                          AND event_type = 'BOOKING_CONFIRMED'
                          AND channel = 'EMAIL'
                        """,
                UUID.class,
                tenantA.tenantId(),
                booking.bookingId()
        );

        WorkerFixture fixture = new WorkerFixture(
                tenantA.tenantId(),
                booking.bookingId(),
                notificationId,
                booking.verificationId()
                        + "@example.test"
        );

        assertThat(load(fixture).status())
                .isEqualTo(NotificationStatus.PENDING);

        return fixture;
    }

    private NotificationOutbox load(
            WorkerFixture fixture
    ) {

        return outbox.findById(
                fixture.tenantId(),
                fixture.notificationId()
        ).orElseThrow();
    }

    private long countAttempts(
            WorkerFixture fixture
    ) {

        Long count = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM notification_attempts
                        WHERE tenant_id = ?
                          AND notification_id = ?
                        """,
                Long.class,
                fixture.tenantId(),
                fixture.notificationId()
        );

        return count == null ? 0L : count;
    }

    private void assertAttemptOutcome(
            WorkerFixture fixture,
            int attemptNumber,
            String expectedOutcome
    ) {

        String outcome = jdbc.queryForObject(
                """
                        SELECT outcome
                        FROM notification_attempts
                        WHERE tenant_id = ?
                          AND notification_id = ?
                          AND attempt_number = ?
                        """,
                String.class,
                fixture.tenantId(),
                fixture.notificationId(),
                attemptNumber
        );

        assertThat(outcome)
                .isEqualTo(expectedOutcome);
    }

    private record WorkerFixture(
            UUID tenantId,
            UUID bookingId,
            UUID notificationId,
            String email
    ) {
    }
}
