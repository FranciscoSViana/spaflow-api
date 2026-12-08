package com.spaflow.notification.adapter.in.event;

import com.spaflow.booking.domain.event.BookingRescheduledEvent;
import com.spaflow.booking.domain.event.BookingStatusChangedEvent;
import com.spaflow.notification.application.service.BookingReminderMaintenanceService;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;

@Component
@Transactional(propagation = Propagation.MANDATORY)
public class BookingReminderMaintenanceEventListener {

    private final BookingReminderMaintenanceService maintenance;

    public BookingReminderMaintenanceEventListener(
            BookingReminderMaintenanceService maintenance
    ) {

        this.maintenance =
                Objects.requireNonNull(maintenance);
    }

    @EventListener
    @Order(200)
    public void onBookingStatusChanged(
            BookingStatusChangedEvent event
    ) {

        Objects.requireNonNull(event);

        switch (event.newStatus()) {

            case CANCELLED,
                 COMPLETED,
                 EXPIRED,
                 NO_SHOW -> maintenance.bookingChanged(
                    event.tenantId(),
                    event.bookingId()
            );

            default -> {
                // No reminder maintenance required.
            }
        }
    }

    @EventListener
    @Order(200)
    public void onBookingRescheduled(
            BookingRescheduledEvent event
    ) {

        Objects.requireNonNull(event);

        maintenance.bookingChanged(
                event.tenantId(),
                event.bookingId()
        );
    }
}
