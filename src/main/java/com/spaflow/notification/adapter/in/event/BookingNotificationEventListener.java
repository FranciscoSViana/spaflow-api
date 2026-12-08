package com.spaflow.notification.adapter.in.event;

import com.spaflow.booking.domain.event.BookingRescheduledEvent;
import com.spaflow.booking.domain.event.BookingStatusChangedEvent;
import com.spaflow.booking.domain.model.BookingStatus;
import com.spaflow.notification.application.port.in.BookingNotificationUseCase;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;

@Component
public class BookingNotificationEventListener {

    private final BookingNotificationUseCase notifications;

    public BookingNotificationEventListener(
            BookingNotificationUseCase notifications
    ) {

        this.notifications =
                Objects.requireNonNull(notifications);
    }

    @EventListener
    @Order(100)
    @Transactional(propagation = Propagation.MANDATORY)
    public void onBookingStatusChanged(
            BookingStatusChangedEvent event
    ) {

        Objects.requireNonNull(event);

        switch (event.newStatus()) {

            case PENDING_CONFIRMATION -> {

                if (event.isCreation()) {

                    notifications.bookingRequested(
                            event.tenantId(),
                            event.bookingId()
                    );
                }
            }

            case CONFIRMED -> {

                if (event.previousStatus()
                        == BookingStatus.PENDING_CONFIRMATION) {

                    notifications.bookingConfirmed(
                            event.tenantId(),
                            event.bookingId()
                    );
                }
            }

            case CANCELLED -> {

                if (event.previousStatus()
                        == BookingStatus.PENDING_CONFIRMATION
                        || event.previousStatus()
                        == BookingStatus.CONFIRMED) {

                    notifications.bookingCancelled(
                            event.tenantId(),
                            event.bookingId()
                    );
                }
            }

            default -> {
                // No notification required.
            }
        }
    }

    @EventListener
    @Order(100)
    @Transactional(propagation = Propagation.MANDATORY)
    public void onBookingRescheduled(
            BookingRescheduledEvent event
    ) {

        Objects.requireNonNull(event);

        notifications.bookingRescheduled(
                event.tenantId(),
                event.bookingId()
        );
    }
}
