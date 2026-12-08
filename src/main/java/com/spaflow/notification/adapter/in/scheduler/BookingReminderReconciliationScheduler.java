package com.spaflow.notification.adapter.in.scheduler;

import com.spaflow.notification.application.service.BookingReminderReconciliationCoordinator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Objects;

@Component
@ConditionalOnProperty(
        prefix = "spaflow.notification.reconciliation",
        name = "enabled",
        havingValue = "true"
)
public class BookingReminderReconciliationScheduler {

    private static final Logger LOGGER =
            LoggerFactory.getLogger(
                    BookingReminderReconciliationScheduler.class
            );

    private final BookingReminderReconciliationCoordinator coordinator;

    public BookingReminderReconciliationScheduler(
            BookingReminderReconciliationCoordinator coordinator
    ) {

        this.coordinator =
                Objects.requireNonNull(coordinator);
    }

    @Scheduled(
            fixedDelayString =
                    "${spaflow.notification.reconciliation.fixed-delay:PT60S}",
            initialDelayString =
                    "${spaflow.notification.reconciliation.fixed-delay:PT60S}"
    )
    public void reconcileReminders() {

        try {

            coordinator.runCycle();

        } catch (RuntimeException exception) {

            LOGGER.error(
                    "Reminder reconciliation scheduler failed. "
                            + "errorType={}",
                    exception.getClass().getSimpleName()
            );
        }
    }
}
