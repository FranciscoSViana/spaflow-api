package com.spaflow.notification.integration;

import com.spaflow.notification.application.port.out.NotificationPayloadCryptoPort;
import com.spaflow.notification.domain.model.NotificationEventType;
import com.spaflow.notification.domain.model.NotificationStatus;
import com.spaflow.notification.support.NotificationIntegrationTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BookingNotificationTransactionalIntegrationTest
        extends NotificationIntegrationTestSupport {

    private static final NotificationEventType REQUESTED =
            NotificationEventType.BOOKING_REQUESTED;

    @Autowired
    private NotificationPayloadCryptoPort crypto;

    @Test
    void shouldAutomaticallyEnqueueNotificationWhenPublicBookingIsCreated()
            throws Exception {

        Fixture fixture = createFixture();

        configureNotifications(
                fixture.tenantId(),
                REQUESTED,
                EMAIL
        );

        PublicBookingFixture booking =
                createPublicBooking(fixture);

        assertThat(countBookings(
                fixture.tenantId()
        )).isEqualTo(1);

        assertThat(countNotifications(
                fixture.tenantId(),
                booking.bookingId()
        )).isEqualTo(1);

        UUID notificationId = findNotificationId(
                fixture.tenantId(),
                booking.bookingId(),
                REQUESTED
        );

        var notification = outbox.findById(
                fixture.tenantId(),
                notificationId
        ).orElseThrow();

        assertThat(notification.tenantId())
                .isEqualTo(fixture.tenantId());

        assertThat(notification.eventType())
                .isEqualTo(REQUESTED);

        assertThat(notification.channel())
                .isEqualTo(EMAIL);

        assertThat(notification.status())
                .isEqualTo(NotificationStatus.PENDING);

        assertThat(notification.reference().id())
                .isEqualTo(booking.bookingId());

        assertThat(notification.reference().revision())
                .isEqualTo(0L);

        assertThat(notification.attempts())
                .isZero();

        assertThat(notification.expiresAt())
                .isAfter(notification.scheduledAt());

        assertThat(notification.expiresAt())
                .isBeforeOrEqualTo(fixture.start());
    }

    @Test
    void shouldAutomaticallyRenderBookingCustomerVariables()
            throws Exception {

        Fixture fixture = createFixture();

        configureNotifications(
                fixture.tenantId(),
                REQUESTED,
                EMAIL
        );

        PublicBookingFixture booking =
                createPublicBooking(fixture);

        UUID notificationId = findNotificationId(
                fixture.tenantId(),
                booking.bookingId(),
                REQUESTED
        );

        var notification = outbox.findById(
                fixture.tenantId(),
                notificationId
        ).orElseThrow();

        var message = crypto.decrypt(
                fixture.tenantId(),
                notificationId,
                notification.payload()
        );

        assertThat(message.body())
                .contains("Cliente Teste")
                .doesNotContain("{{customerName}}");

        assertThat(message.destination())
                .isEqualTo(
                        booking.verificationId()
                                + "@example.test"
                );

        assertThat(notification.payload().ciphertext())
                .doesNotContain("Cliente Teste")
                .doesNotContain(message.destination());
    }

    @Test
    void shouldCreateBookingWithoutNotificationWhenPreferenceIsDisabled()
            throws Exception {

        Fixture fixture = createFixture();

        configurePreference(
                fixture.tenantId(),
                REQUESTED,
                EMAIL,
                false
        );

        configureTemplate(
                fixture.tenantId(),
                REQUESTED,
                EMAIL
        );

        PublicBookingFixture booking =
                createPublicBooking(fixture);

        assertThat(countBookings(
                fixture.tenantId()
        )).isEqualTo(1);

        assertThat(countNotifications(
                fixture.tenantId(),
                booking.bookingId()
        )).isZero();
    }

    @Test
    void shouldCreateBookingWithoutNotificationWhenTemplateIsMissing()
            throws Exception {

        Fixture fixture = createFixture();

        configurePreference(
                fixture.tenantId(),
                REQUESTED,
                EMAIL,
                true
        );

        PublicBookingFixture booking =
                createPublicBooking(fixture);

        assertThat(countBookings(
                fixture.tenantId()
        )).isEqualTo(1);

        assertThat(countNotifications(
                fixture.tenantId(),
                booking.bookingId()
        )).isZero();
    }

    @Test
    void shouldCreateBookingWithoutNotificationWhenPreferenceIsMissing()
            throws Exception {

        Fixture fixture = createFixture();

        configureTemplate(
                fixture.tenantId(),
                REQUESTED,
                EMAIL
        );

        PublicBookingFixture booking =
                createPublicBooking(fixture);

        assertThat(countBookings(
                fixture.tenantId()
        )).isEqualTo(1);

        assertThat(countNotifications(
                fixture.tenantId(),
                booking.bookingId()
        )).isZero();
    }

    @Test
    void shouldUseOnlyNotificationConfigurationFromBookingTenant()
            throws Exception {

        Fixture tenantA = createFixture();

        Fixture tenantB = createFixture();

        configureNotifications(
                tenantA.tenantId(),
                REQUESTED,
                EMAIL
        );

        PublicBookingFixture bookingA =
                createPublicBooking(tenantA);

        PublicBookingFixture bookingB =
                createPublicBooking(tenantB);

        assertThat(countNotifications(
                tenantA.tenantId(),
                bookingA.bookingId()
        )).isEqualTo(1);

        assertThat(countNotifications(
                tenantB.tenantId(),
                bookingB.bookingId()
        )).isZero();

        assertThat(countNotifications(
                tenantB.tenantId(),
                bookingA.bookingId()
        )).isZero();

        assertThat(countNotifications(
                tenantA.tenantId(),
                bookingB.bookingId()
        )).isZero();
    }

    @Test
    void shouldRollbackPublicBookingWhenNotificationPersistenceFails()
            throws Exception {

        Fixture fixture = createFixture();

        configureNotifications(
                fixture.tenantId(),
                REQUESTED,
                EMAIL
        );

        String constraint =
                installOutboxFailureConstraint(
                        fixture.tenantId()
                );

        try {

            assertThatThrownBy(() ->
                    createPublicBooking(fixture)
            ).isInstanceOfAny(
                    Exception.class,
                    AssertionError.class
            );

            assertThat(countBookings(
                    fixture.tenantId()
            )).isZero();

            assertThat(countTenantNotifications(
                    fixture.tenantId()
            )).isZero();

        } finally {

            removeOutboxFailureConstraint(
                    constraint
            );
        }

        PublicBookingFixture retry =
                createPublicBooking(fixture);

        assertThat(countBookings(
                fixture.tenantId()
        )).isEqualTo(1);

        assertThat(countNotifications(
                fixture.tenantId(),
                retry.bookingId()
        )).isEqualTo(1);
    }

    @Test
    void shouldNotRollbackAnotherTenantWhenOutboxConstraintRejectsFirstTenant()
            throws Exception {

        Fixture tenantA = createFixture();

        Fixture tenantB = createFixture();

        configureNotifications(
                tenantA.tenantId(),
                REQUESTED,
                EMAIL
        );

        configureNotifications(
                tenantB.tenantId(),
                REQUESTED,
                EMAIL
        );

        String constraint =
                installOutboxFailureConstraint(
                        tenantA.tenantId()
                );

        try {

            assertThatThrownBy(() ->
                    createPublicBooking(tenantA)
            ).isInstanceOfAny(
                    Exception.class,
                    AssertionError.class
            );

            PublicBookingFixture bookingB =
                    createPublicBooking(tenantB);

            assertThat(countBookings(
                    tenantA.tenantId()
            )).isZero();

            assertThat(countTenantNotifications(
                    tenantA.tenantId()
            )).isZero();

            assertThat(countBookings(
                    tenantB.tenantId()
            )).isEqualTo(1);

            assertThat(countNotifications(
                    tenantB.tenantId(),
                    bookingB.bookingId()
            )).isEqualTo(1);

        } finally {

            removeOutboxFailureConstraint(
                    constraint
            );
        }
    }

    private UUID findNotificationId(
            UUID tenantId,
            UUID bookingId,
            NotificationEventType eventType
    ) {

        return jdbc.queryForObject(
                """
                        SELECT id
                        FROM notification_outbox
                        WHERE tenant_id = ?
                          AND reference_type = 'BOOKING'
                          AND reference_id = ?
                          AND event_type = ?
                          AND channel = 'EMAIL'
                        """,
                UUID.class,
                tenantId,
                bookingId,
                eventType.name()
        );
    }

    private long countBookings(
            UUID tenantId
    ) {

        Long count = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM appointments
                        WHERE tenant_id = ?
                        """,
                Long.class,
                tenantId
        );

        return count == null ? 0L : count;
    }

    private long countTenantNotifications(
            UUID tenantId
    ) {

        Long count = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM notification_outbox
                        WHERE tenant_id = ?
                        """,
                Long.class,
                tenantId
        );

        return count == null ? 0L : count;
    }

    private String installOutboxFailureConstraint(
            UUID tenantId
    ) {

        String constraintName =
                "test_outbox_failure_"
                        + UUID.randomUUID()
                        .toString()
                        .replace("-", "");

        jdbc.execute(
                """
                        ALTER TABLE notification_outbox
                        ADD CONSTRAINT %s
                        CHECK (
                            tenant_id <> '%s'::uuid
                        )
                        NOT VALID
                        """.formatted(
                        constraintName,
                        tenantId
                )
        );

        return constraintName;
    }

    private void removeOutboxFailureConstraint(
            String constraintName
    ) {

        jdbc.execute(
                """
                        ALTER TABLE notification_outbox
                        DROP CONSTRAINT IF EXISTS %s
                        """.formatted(
                        constraintName
                )
        );
    }
}
