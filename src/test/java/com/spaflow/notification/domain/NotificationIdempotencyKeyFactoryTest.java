package com.spaflow.notification.domain;

import com.spaflow.notification.domain.exception.NotificationDomainException;
import com.spaflow.notification.domain.model.NotificationChannel;
import com.spaflow.notification.domain.model.NotificationEventType;
import com.spaflow.notification.domain.model.NotificationReference;
import com.spaflow.notification.domain.service.NotificationIdempotencyKeyFactory;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class NotificationIdempotencyKeyFactoryTest {

    private final NotificationIdempotencyKeyFactory factory =
            new NotificationIdempotencyKeyFactory();

    private final UUID tenantId =
            UUID.randomUUID();

    private final UUID bookingId =
            UUID.randomUUID();

    @Test
    void shouldGenerateDeterministicKey() {

        String first = bookingKey(0);

        String second = bookingKey(0);

        assertEquals(first, second);
    }

    @Test
    void shouldGenerateSha256HexadecimalKey() {

        String key = bookingKey(0);

        assertEquals(64, key.length());

        assertTrue(
                key.matches("[a-f0-9]{64}")
        );
    }

    @Test
    void shouldIsolateTenants() {

        String first = bookingKey(0);

        String second = factory.create(
                UUID.randomUUID(),
                NotificationEventType.BOOKING_CONFIRMED,
                NotificationChannel.EMAIL,
                NotificationReference.booking(
                        bookingId,
                        0
                )
        );

        assertNotEquals(first, second);
    }

    @Test
    void shouldIsolateChannels() {

        String first = bookingKey(0);

        String second = factory.create(
                tenantId,
                NotificationEventType.BOOKING_CONFIRMED,
                NotificationChannel.SMS,
                NotificationReference.booking(
                        bookingId,
                        0
                )
        );

        assertNotEquals(first, second);
    }

    @Test
    void shouldIsolateEvents() {

        String first = bookingKey(0);

        String second = factory.create(
                tenantId,
                NotificationEventType.BOOKING_CANCELLED,
                NotificationChannel.EMAIL,
                NotificationReference.booking(
                        bookingId,
                        0
                )
        );

        assertNotEquals(first, second);
    }

    @Test
    void shouldIsolateBookingRevisions() {

        assertNotEquals(
                bookingKey(0),
                bookingKey(1)
        );
    }

    @Test
    void shouldIsolateDifferentBookings() {

        String first = bookingKey(0);

        String second = factory.create(
                tenantId,
                NotificationEventType.BOOKING_CONFIRMED,
                NotificationChannel.EMAIL,
                NotificationReference.booking(
                        UUID.randomUUID(),
                        0
                )
        );

        assertNotEquals(first, second);
    }

    @Test
    void shouldGeneratePaymentKey() {

        UUID paymentId = UUID.randomUUID();

        String first = factory.create(
                tenantId,
                NotificationEventType.PAYMENT_RECEIVED,
                NotificationChannel.EMAIL,
                NotificationReference.payment(paymentId)
        );

        String second = factory.create(
                tenantId,
                NotificationEventType.PAYMENT_RECEIVED,
                NotificationChannel.EMAIL,
                NotificationReference.payment(paymentId)
        );

        assertEquals(first, second);
    }

    @Test
    void shouldIsolatePaymentAndRefund() {

        UUID referenceId = UUID.randomUUID();

        String payment = factory.create(
                tenantId,
                NotificationEventType.PAYMENT_RECEIVED,
                NotificationChannel.EMAIL,
                NotificationReference.payment(referenceId)
        );

        String refund = factory.create(
                tenantId,
                NotificationEventType.PAYMENT_REFUNDED,
                NotificationChannel.EMAIL,
                NotificationReference.refund(referenceId)
        );

        assertNotEquals(payment, refund);
    }

    @Test
    void shouldRejectIncompatibleReference() {

        assertThrows(
                NotificationDomainException.class,
                () -> factory.create(
                        tenantId,
                        NotificationEventType.PAYMENT_RECEIVED,
                        NotificationChannel.EMAIL,
                        NotificationReference.booking(
                                bookingId,
                                0
                        )
                )
        );
    }

    @Test
    void shouldRejectMissingTenant() {

        assertThrows(
                NullPointerException.class,
                () -> factory.create(
                        null,
                        NotificationEventType.BOOKING_CONFIRMED,
                        NotificationChannel.EMAIL,
                        NotificationReference.booking(
                                bookingId,
                                0
                        )
                )
        );
    }

    private String bookingKey(
            long revision
    ) {

        return factory.create(
                tenantId,
                NotificationEventType.BOOKING_CONFIRMED,
                NotificationChannel.EMAIL,
                NotificationReference.booking(
                        bookingId,
                        revision
                )
        );
    }
}
