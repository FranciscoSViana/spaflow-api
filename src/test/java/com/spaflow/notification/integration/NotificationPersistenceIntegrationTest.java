package com.spaflow.notification.integration;

import com.spaflow.notification.application.port.in.NotificationEnqueueUseCase;
import com.spaflow.notification.application.port.out.NotificationPayloadCryptoPort;
import com.spaflow.notification.domain.model.NotificationOutbox;
import com.spaflow.notification.domain.model.NotificationStatus;
import com.spaflow.notification.support.NotificationIntegrationTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NotificationPersistenceIntegrationTest
        extends NotificationIntegrationTestSupport {

    @Autowired
    private NotificationPayloadCryptoPort crypto;

    @Test
    void shouldApplyAllNotificationMigrations() {

        Integer count = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM flyway_schema_history
                        WHERE version IN (
                            '050',
                            '051',
                            '052',
                            '053',
                            '054',
                            '055',
                            '056'
                        )
                        AND success = true
                        """,
                Integer.class
        );

        assertThat(count).isEqualTo(7);
    }

    @Test
    void shouldPersistNotificationWithEncryptedPayload() throws Exception {

        Fixture fixture = createFixture();

        PublicBookingFixture booking =
                createPublicBooking(fixture);

        configureNotifications(
                fixture.tenantId(),
                CONFIRMED,
                EMAIL
        );

        var result = enqueueNotification(
                command(fixture, booking.bookingId())
        );

        assertThat(result.outcome())
                .isEqualTo(
                        NotificationEnqueueUseCase.Outcome.ENQUEUED
                );

        NotificationOutbox persisted = outbox.findById(
                fixture.tenantId(),
                result.notificationId()
        ).orElseThrow();

        assertThat(persisted.status())
                .isEqualTo(NotificationStatus.PENDING);

        assertThat(persisted.attempts())
                .isZero();

        assertThat(persisted.tenantId())
                .isEqualTo(fixture.tenantId());

        assertThat(persisted.reference().id())
                .isEqualTo(booking.bookingId());

        assertThat(persisted.payload().ciphertext())
                .isNotBlank()
                .doesNotContain(DESTINATION)
                .doesNotContain("Cliente de integração");

        assertThat(persisted.payload().keyVersion())
                .isEqualTo("v1");

        var decrypted = crypto.decrypt(
                fixture.tenantId(),
                persisted.id(),
                persisted.payload()
        );

        assertThat(decrypted.destination())
                .isEqualTo(DESTINATION);

        assertThat(decrypted.body())
                .contains("Cliente de integração");
    }

    @Test
    void shouldNotDuplicateNotificationWhenCommandIsRepeated() throws Exception {

        Fixture fixture = createFixture();

        PublicBookingFixture booking =
                createPublicBooking(fixture);

        configureNotifications(
                fixture.tenantId(),
                CONFIRMED,
                EMAIL
        );

        var command = command(
                fixture,
                booking.bookingId()
        );

        var first = enqueueNotification(command);

        var second = enqueueNotification(command);

        assertThat(first.outcome())
                .isEqualTo(
                        NotificationEnqueueUseCase.Outcome.ENQUEUED
                );

        assertThat(second.outcome())
                .isEqualTo(
                        NotificationEnqueueUseCase
                                .Outcome.ALREADY_ENQUEUED
                );

        assertThat(second.notificationId())
                .isEqualTo(first.notificationId());

        assertThat(countNotifications(
                fixture.tenantId(),
                booking.bookingId()
        )).isEqualTo(1);
    }

    @Test
    void shouldIsolateNotificationsBetweenTenants() throws Exception {

        Fixture tenantA = createFixture();

        Fixture tenantB = createFixture();

        PublicBookingFixture booking =
                createPublicBooking(tenantA);

        configureNotifications(
                tenantA.tenantId(),
                CONFIRMED,
                EMAIL
        );

        var result = enqueueNotification(
                command(tenantA, booking.bookingId())
        );

        assertThat(result.outcome())
                .isEqualTo(
                        NotificationEnqueueUseCase.Outcome.ENQUEUED
                );

        assertThat(outbox.findById(
                tenantA.tenantId(),
                result.notificationId()
        )).isPresent();

        assertThat(outbox.findById(
                tenantB.tenantId(),
                result.notificationId()
        )).isEmpty();

        assertThat(countNotifications(
                tenantB.tenantId(),
                booking.bookingId()
        )).isZero();
    }

    @Test
    void shouldRejectPayloadDecryptionUsingAnotherTenant() throws Exception {

        Fixture tenantA = createFixture();

        Fixture tenantB = createFixture();

        PublicBookingFixture booking =
                createPublicBooking(tenantA);

        configureNotifications(
                tenantA.tenantId(),
                CONFIRMED,
                EMAIL
        );

        var result = enqueueNotification(
                command(tenantA, booking.bookingId())
        );

        NotificationOutbox persisted = outbox.findById(
                tenantA.tenantId(),
                result.notificationId()
        ).orElseThrow();

        assertThatThrownBy(() ->
                crypto.decrypt(
                        tenantB.tenantId(),
                        persisted.id(),
                        persisted.payload()
                )
        ).isInstanceOf(RuntimeException.class);
    }

    @Test
    void shouldRejectPayloadDecryptionUsingAnotherNotificationId() throws Exception {

        Fixture fixture = createFixture();

        PublicBookingFixture booking =
                createPublicBooking(fixture);

        configureNotifications(
                fixture.tenantId(),
                CONFIRMED,
                EMAIL
        );

        var result = enqueueNotification(
                command(fixture, booking.bookingId())
        );

        NotificationOutbox persisted = outbox.findById(
                fixture.tenantId(),
                result.notificationId()
        ).orElseThrow();

        assertThatThrownBy(() ->
                crypto.decrypt(
                        fixture.tenantId(),
                        UUID.randomUUID(),
                        persisted.payload()
                )
        ).isInstanceOf(RuntimeException.class);
    }

    @Test
    void shouldRollbackNotificationWithOuterTransaction() throws Exception {

        Fixture fixture = createFixture();

        PublicBookingFixture booking =
                createPublicBooking(fixture);

        configureNotifications(
                fixture.tenantId(),
                CONFIRMED,
                EMAIL
        );

        var command = command(
                fixture,
                booking.bookingId()
        );

        transactions.executeWithoutResult(status -> {

            var result = enqueue.enqueue(command);

            assertThat(result.outcome())
                    .isEqualTo(
                            NotificationEnqueueUseCase
                                    .Outcome.ENQUEUED
                    );

            assertThat(countNotifications(
                    fixture.tenantId(),
                    booking.bookingId()
            )).isEqualTo(1);

            status.setRollbackOnly();
        });

        assertThat(countNotifications(
                fixture.tenantId(),
                booking.bookingId()
        )).isZero();

        var retry = enqueueNotification(command);

        assertThat(retry.outcome())
                .isEqualTo(
                        NotificationEnqueueUseCase.Outcome.ENQUEUED
                );
    }

    @Test
    void shouldNotPersistNotificationWhenPreferenceIsDisabled() throws Exception {

        Fixture fixture = createFixture();

        PublicBookingFixture booking =
                createPublicBooking(fixture);

        configurePreference(
                fixture.tenantId(),
                CONFIRMED,
                EMAIL,
                false
        );

        configureTemplate(
                fixture.tenantId(),
                CONFIRMED,
                EMAIL
        );

        var result = enqueueNotification(
                command(fixture, booking.bookingId())
        );

        assertThat(result.outcome())
                .isEqualTo(
                        NotificationEnqueueUseCase.Outcome.DISABLED
                );

        assertThat(result.notificationId())
                .isNull();

        assertThat(countNotifications(
                fixture.tenantId(),
                booking.bookingId()
        )).isZero();
    }

    @Test
    void shouldNotPersistNotificationWithoutActiveTemplate() throws Exception {

        Fixture fixture = createFixture();

        PublicBookingFixture booking =
                createPublicBooking(fixture);

        configurePreference(
                fixture.tenantId(),
                CONFIRMED,
                EMAIL,
                true
        );

        var result = enqueueNotification(
                command(fixture, booking.bookingId())
        );

        assertThat(result.outcome())
                .isEqualTo(
                        NotificationEnqueueUseCase
                                .Outcome.TEMPLATE_NOT_CONFIGURED
                );

        assertThat(result.notificationId())
                .isNull();

        assertThat(countNotifications(
                fixture.tenantId(),
                booking.bookingId()
        )).isZero();
    }

    @Test
    void shouldNotPersistExpiredNotification() throws Exception {

        Fixture fixture = createFixture();

        PublicBookingFixture booking =
                createPublicBooking(fixture);

        configureNotifications(
                fixture.tenantId(),
                CONFIRMED,
                EMAIL
        );

        Instant now = databaseNow();

        var command = createNotificationCommand(
                fixture.tenantId(),
                booking.bookingId(),
                0L,
                CONFIRMED,
                now.minus(2, ChronoUnit.HOURS),
                now.minus(1, ChronoUnit.HOURS)
        );

        var result = enqueueNotification(command);

        assertThat(result.outcome())
                .isEqualTo(
                        NotificationEnqueueUseCase.Outcome.EXPIRED
                );

        assertThat(countNotifications(
                fixture.tenantId(),
                booking.bookingId()
        )).isZero();
    }

    private NotificationEnqueueUseCase.EnqueueCommand command(
            Fixture fixture,
            UUID bookingId
    ) {

        Instant now = databaseNow();

        return createNotificationCommand(
                fixture.tenantId(),
                bookingId,
                0L,
                CONFIRMED,
                now.plus(5, ChronoUnit.MINUTES),
                fixture.start()
        );
    }
}
