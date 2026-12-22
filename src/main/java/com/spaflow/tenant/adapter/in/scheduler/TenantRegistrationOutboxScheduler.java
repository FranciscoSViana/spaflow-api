package com.spaflow.tenant.adapter.in.scheduler;

import com.spaflow.tenant.application.usecase.TenantRegistrationOutboxWorker;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@Profile("prod | production")
@ConditionalOnProperty(
        prefix = "spaflow.tenant.registration.outbox",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class TenantRegistrationOutboxScheduler {

    private final TenantRegistrationOutboxWorker worker;

    public TenantRegistrationOutboxScheduler(
            TenantRegistrationOutboxWorker worker
    ) {

        this.worker = worker;
    }

    @Scheduled(
            fixedDelayString =
                    "${spaflow.tenant.registration.outbox.fixed-delay-ms:5000}"
    )
    public void process() {

        worker.processBatch();
    }
}
