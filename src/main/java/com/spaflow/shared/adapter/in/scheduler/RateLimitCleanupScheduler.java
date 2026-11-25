package com.spaflow.shared.adapter.in.scheduler;

import com.spaflow.shared.application.port.out.RateLimitRepositoryPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(
        prefix = "spaflow.security.rate-limit.cleanup",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class RateLimitCleanupScheduler {

    private static final Logger log =
            LoggerFactory.getLogger(
                    RateLimitCleanupScheduler.class
            );

    private static final int BATCH_SIZE = 1000;

    private static final int MAX_BATCHES = 10;

    private final RateLimitRepositoryPort repository;

    public RateLimitCleanupScheduler(
            RateLimitRepositoryPort repository
    ) {
        this.repository = repository;
    }

    @Scheduled(
            fixedDelayString =
                    "${spaflow.security.rate-limit.cleanup.delay-ms:60000}"
    )
    public void execute() {

        try {

            int total = 0;

            for (int batch = 0; batch < MAX_BATCHES; batch++) {

                int deleted =
                        repository.deleteExpired(BATCH_SIZE);

                total += deleted;

                if (deleted < BATCH_SIZE) {
                    break;
                }
            }

            if (total > 0) {

                log.debug(
                        "Contadores expirados removidos: {}",
                        total
                );
            }

        } catch (RuntimeException exception) {

            log.error(
                    "Falha na limpeza de rate limiting. exceptionType={}",
                    exception.getClass().getSimpleName()
            );
        }
    }
}
