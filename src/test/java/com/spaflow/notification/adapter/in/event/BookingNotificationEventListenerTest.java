package com.spaflow.notification.adapter.in.event;

import com.spaflow.booking.domain.event.BookingRescheduledEvent;
import com.spaflow.booking.domain.event.BookingStatusChangedEvent;
import com.spaflow.booking.domain.model.BookingStatus;
import com.spaflow.notification.application.port.in.BookingNotificationUseCase;
import com.spaflow.notification.domain.exception.NotificationDomainException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class BookingNotificationEventListenerTest {

    private static final UUID TENANT_ID =
            UUID.randomUUID();

    private static final UUID BOOKING_ID =
            UUID.randomUUID();

    private static final Instant NOW =
            Instant.parse("2026-12-07T15:00:00Z");

    private BookingNotificationUseCase notifications;

    private BookingNotificationEventListener listener;

    @BeforeEach
    void setUp() {

        notifications =
                mock(BookingNotificationUseCase.class);

        listener =
                new BookingNotificationEventListener(
                        notifications
                );
    }

    @Test
    void shouldNotifyBookingCreation() {

        listener.onBookingStatusChanged(
                statusEvent(
                        null,
                        BookingStatus.PENDING_CONFIRMATION
                )
        );

        verify(notifications).bookingRequested(
                TENANT_ID,
                BOOKING_ID
        );

        verifyNoMoreInteractions(notifications);
    }

    @Test
    void shouldNotifyBookingConfirmation() {

        listener.onBookingStatusChanged(
                statusEvent(
                        BookingStatus.PENDING_CONFIRMATION,
                        BookingStatus.CONFIRMED
                )
        );

        verify(notifications).bookingConfirmed(
                TENANT_ID,
                BOOKING_ID
        );

        verifyNoMoreInteractions(notifications);
    }

    @Test
    void shouldNotifyPendingBookingCancellation() {

        listener.onBookingStatusChanged(
                statusEvent(
                        BookingStatus.PENDING_CONFIRMATION,
                        BookingStatus.CANCELLED
                )
        );

        verify(notifications).bookingCancelled(
                TENANT_ID,
                BOOKING_ID
        );

        verifyNoMoreInteractions(notifications);
    }

    @Test
    void shouldNotifyConfirmedBookingCancellation() {

        listener.onBookingStatusChanged(
                statusEvent(
                        BookingStatus.CONFIRMED,
                        BookingStatus.CANCELLED
                )
        );

        verify(notifications).bookingCancelled(
                TENANT_ID,
                BOOKING_ID
        );

        verifyNoMoreInteractions(notifications);
    }

    @Test
    void shouldIgnoreAutomaticExpiration() {

        listener.onBookingStatusChanged(
                statusEvent(
                        BookingStatus.PENDING_CONFIRMATION,
                        BookingStatus.EXPIRED
                )
        );

        verifyNoInteractions(notifications);
    }

    @Test
    void shouldIgnoreBookingCompletion() {

        listener.onBookingStatusChanged(
                statusEvent(
                        BookingStatus.CONFIRMED,
                        BookingStatus.COMPLETED
                )
        );

        verifyNoInteractions(notifications);
    }

    @Test
    void shouldIgnoreBookingNoShow() {

        listener.onBookingStatusChanged(
                statusEvent(
                        BookingStatus.CONFIRMED,
                        BookingStatus.NO_SHOW
                )
        );

        verifyNoInteractions(notifications);
    }

    @Test
    void shouldIgnorePendingStatusWithoutCreation() {

        listener.onBookingStatusChanged(
                statusEvent(
                        BookingStatus.CONFIRMED,
                        BookingStatus.PENDING_CONFIRMATION
                )
        );

        verifyNoInteractions(notifications);
    }

    @Test
    void shouldNotifyBookingReschedule() {

        listener.onBookingRescheduled(
                rescheduledEvent()
        );

        verify(notifications).bookingRescheduled(
                TENANT_ID,
                BOOKING_ID
        );

        verifyNoMoreInteractions(notifications);
    }

    @Test
    void shouldPropagateNotificationFailure() {

        doThrow(
                new NotificationDomainException(
                        "Notification enqueue failed"
                )
        ).when(notifications).bookingConfirmed(
                TENANT_ID,
                BOOKING_ID
        );

        assertThatThrownBy(() ->
                listener.onBookingStatusChanged(
                        statusEvent(
                                BookingStatus.PENDING_CONFIRMATION,
                                BookingStatus.CONFIRMED
                        )
                )
        ).isInstanceOf(
                NotificationDomainException.class
        );
    }

    @Test
    void shouldRejectStatusEventWithoutTransition() {

        assertThatThrownBy(() ->
                statusEvent(
                        BookingStatus.CONFIRMED,
                        BookingStatus.CONFIRMED
                )
        ).isInstanceOf(
                IllegalArgumentException.class
        );
    }

    @Test
    void shouldRejectRescheduleWithoutChanges() {

        Instant start = NOW.plusSeconds(3600);

        Instant end = start.plusSeconds(3600);

        assertThatThrownBy(() ->
                new BookingRescheduledEvent(
                        TENANT_ID,
                        BOOKING_ID,
                        start,
                        end,
                        start,
                        end,
                        NOW
                )
        ).isInstanceOf(
                IllegalArgumentException.class
        );
    }

    private BookingStatusChangedEvent statusEvent(
            BookingStatus previous,
            BookingStatus current
    ) {

        return new BookingStatusChangedEvent(
                TENANT_ID,
                BOOKING_ID,
                previous,
                current,
                NOW
        );
    }

    private BookingRescheduledEvent rescheduledEvent() {

        Instant previousStart =
                NOW.plusSeconds(3600);

        Instant previousEnd =
                previousStart.plusSeconds(3600);

        Instant newStart =
                previousStart.plusSeconds(7200);

        Instant newEnd =
                newStart.plusSeconds(3600);

        return new BookingRescheduledEvent(
                TENANT_ID,
                BOOKING_ID,
                previousStart,
                previousEnd,
                newStart,
                newEnd,
                NOW
        );
    }
}
