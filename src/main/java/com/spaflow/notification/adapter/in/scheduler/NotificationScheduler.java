package com.spaflow.notification.adapter.in.scheduler;

import com.spaflow.notification.application.service.NotificationWorker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicBoolean;

@Component
@ConditionalOnProperty(
        prefix = "spaflow.notification.worker",
        name = "enabled",
        havingValue = "true"
)
public class NotificationScheduler {

    private static final Logger LOGGER =
            LoggerFactory.getLogger(NotificationScheduler.class);

    private final NotificationWorker worker;

    private final AtomicBoolean running =
            new AtomicBoolean(false);

    public NotificationScheduler(
            NotificationWorker worker
    ) {

        this.worker = worker;
    }

    @Scheduled(
            fixedDelayString =
                    "${spaflow.notification.worker.fixed-delay:PT5S}"
    )
    public void processNotifications() {

        if (!running.compareAndSet(false, true)) {
            return;
        }

        try {

            worker.runCycle();

        } catch (RuntimeException exception) {

            LOGGER.error(
                    "Notification scheduler cycle failed. "
                            + "errorType={}",
                    exception.getClass().getSimpleName()
            );

        } finally {

            running.set(false);
        }
    }
}
