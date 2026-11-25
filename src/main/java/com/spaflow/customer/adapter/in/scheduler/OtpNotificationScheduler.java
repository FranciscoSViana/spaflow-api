package com.spaflow.customer.adapter.in.scheduler;

import com.spaflow.customer.application.usecase.OtpNotificationWorker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(
        prefix = "spaflow.public-booking.verification.outbox",
        name = "enabled",
        havingValue = "true"
)
@ConditionalOnProperty(
        prefix = "spaflow.public-booking.verification.outbox",
        name = "scheduler-enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class OtpNotificationScheduler {

    private static final Logger log =
            LoggerFactory.getLogger(
                    OtpNotificationScheduler.class
            );

    private final OtpNotificationWorker worker;

    public OtpNotificationScheduler(
            OtpNotificationWorker worker
    ) {
        this.worker = worker;
    }

    @Scheduled(
            fixedDelayString =
                    "${spaflow.public-booking.verification.outbox.delay-ms:2000}"
    )
    public void execute() {

        try {

            worker.process();

        } catch (RuntimeException exception) {

            log.error(
                    "Falha no processamento do outbox OTP. exceptionType={}",
                    exception.getClass().getSimpleName()
            );
        }
    }
}
