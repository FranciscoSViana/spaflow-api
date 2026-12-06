package com.spaflow.identity.adapter.in.scheduler;

import com.spaflow.identity.application.usecase.SecurityAuditOutboxWorker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(
        prefix = "spaflow.security.audit.outbox",
        name = "scheduler-enabled",
        havingValue = "true",
        matchIfMissing = false
)
public class SecurityAuditOutboxScheduler {

    private static final Logger log =
            LoggerFactory.getLogger(
                    SecurityAuditOutboxScheduler.class
            );

    private final SecurityAuditOutboxWorker worker;

    public SecurityAuditOutboxScheduler(
            SecurityAuditOutboxWorker worker
    ) {

        this.worker = worker;
    }

    @Scheduled(
            fixedDelayString =
                    "${spaflow.security.audit.outbox.delay-ms:2000}"
    )
    public void execute() {

        try {

            int handled = worker.process();

            if (handled > 0) {

                log.debug(
                        "Security audit outbox: handled={}",
                        handled
                );
            }

        } catch (RuntimeException exception) {

            log.error(
                    "Falha no processamento da security audit outbox. exceptionType={}",
                    exception.getClass().getSimpleName()
            );
        }
    }
}
