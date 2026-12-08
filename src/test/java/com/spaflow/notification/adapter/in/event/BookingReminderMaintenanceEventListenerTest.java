package com.spaflow.notification.adapter.in.event;

import com.spaflow.booking.domain.event.BookingRescheduledEvent;
import com.spaflow.booking.domain.event.BookingStatusChangedEvent;
import com.spaflow.booking.domain.model.BookingStatus;
import com.spaflow.notification.application.service.BookingReminderMaintenanceService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class BookingReminderMaintenanceEventListenerTest {

    private static final UUID TENANT_ID =
            UUID.randomUUID();

    private static final UUID BOOKING_ID =
            UUID.randomUUID();

    private static final Instant NOW =
            Instant.parse("2026-12-08T15:00:00Z");

    private BookingReminderMaintenanceService maintenance;

    private BookingReminderMaintenanceEventListener listener;

    @BeforeEach
    void setUp() {

        maintenance = mock(
                BookingReminderMaintenanceService.class
        );

        listener =
                new BookingReminderMaintenanceEventListener(
                        maintenance
                );
    }

    @ParameterizedTest
    @EnumSource(
            value = BookingStatus.class,
            names = {
                    "CANCELLED",
                    "COMPLETED",
                    "NO_SHOW"
            }
    )
    void shouldMaintainRemindersForTerminalStatus(
            BookingStatus status
    ) {

        listener.onBookingStatusChanged(
                new BookingStatusChangedEvent(
                        TENANT_ID,
                        BOOKING_ID,
                        BookingStatus.CONFIRMED,
                        status,
                        NOW
                )
        );

        verify(maintenance).bookingChanged(
                TENANT_ID,
                BOOKING_ID
        );

        verifyNoMoreInteractions(maintenance);
    }

    @Test
    void shouldMaintainRemindersWhenBookingExpires() {

        listener.onBookingStatusChanged(
                new BookingStatusChangedEvent(
                        TENANT_ID,
                        BOOKING_ID,
                        BookingStatus.PENDING_CONFIRMATION,
                        BookingStatus.EXPIRED,
                        NOW
                )
        );

        verify(maintenance).bookingChanged(
                TENANT_ID,
                BOOKING_ID
        );
    }

    @Test
    void shouldIgnoreBookingCreation() {

        listener.onBookingStatusChanged(
                new BookingStatusChangedEvent(
                        TENANT_ID,
                        BOOKING_ID,
                        null,
                        BookingStatus.PENDING_CONFIRMATION,
                        NOW
                )
        );

        verifyNoInteractions(maintenance);
    }

    @Test
    void shouldIgnoreBookingConfirmation() {

        listener.onBookingStatusChanged(
                new BookingStatusChangedEvent(
                        TENANT_ID,
                        BOOKING_ID,
                        BookingStatus.PENDING_CONFIRMATION,
                        BookingStatus.CONFIRMED,
                        NOW
                )
        );

        verifyNoInteractions(maintenance);
    }

    @Test
    void shouldMaintainRemindersAfterReschedule() {

        listener.onBookingRescheduled(
                rescheduledEvent()
        );

        verify(maintenance).bookingChanged(
                TENANT_ID,
                BOOKING_ID
        );

        verifyNoMoreInteractions(maintenance);
    }

    @Test
    void shouldPropagateMaintenanceFailure() {

        IllegalStateException failure =
                new IllegalStateException(
                        "Reminder maintenance failure"
                );

        doThrow(failure)
                .when(maintenance)
                .bookingChanged(
                        TENANT_ID,
                        BOOKING_ID
                );

        assertSame(
                failure,
                assertThrows(
                        IllegalStateException.class,
                        () -> listener.onBookingRescheduled(
                                rescheduledEvent()
                        )
                )
        );
    }

    @Test
    void shouldRejectNullStatusEvent() {

        assertThrows(
                NullPointerException.class,
                () -> listener.onBookingStatusChanged(null)
        );

        verifyNoInteractions(maintenance);
    }

    @Test
    void shouldRejectNullRescheduleEvent() {

        assertThrows(
                NullPointerException.class,
                () -> listener.onBookingRescheduled(null)
        );

        verifyNoInteractions(maintenance);
    }

    private BookingRescheduledEvent rescheduledEvent() {

        Instant previousStart =
                NOW.plusSeconds(86400);

        Instant previousEnd =
                previousStart.plusSeconds(3600);

        Instant newStart =
                previousStart.plusSeconds(86400);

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
