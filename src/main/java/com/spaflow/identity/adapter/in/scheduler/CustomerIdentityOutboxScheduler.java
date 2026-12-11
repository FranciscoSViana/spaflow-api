package com.spaflow.identity.adapter.in.scheduler;

import com.spaflow.identity.application.usecase.CustomerIdentityOutboxWorker;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(
        prefix = "spaflow.identity.outbox",
        name = "enabled",
        havingValue = "true"
)
public class CustomerIdentityOutboxScheduler {

    private final CustomerIdentityOutboxWorker worker;

    public CustomerIdentityOutboxScheduler(
            CustomerIdentityOutboxWorker worker
    ) {
        this.worker = worker;
    }

    @Scheduled(
            fixedDelayString =
                    "${spaflow.identity.outbox.fixed-delay-ms:5000}"
    )
    public void process() {

        worker.processBatch();
    }
}
