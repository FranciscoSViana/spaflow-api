package com.spaflow.identity.config;

import com.spaflow.identity.domain.model.SecurityAuditOutboxPolicy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

@Configuration(proxyBeanMethods = false)
public class SecurityAuditOutboxConfiguration {

    @Bean
    public SecurityAuditOutboxPolicy securityAuditOutboxPolicy(

            @Value("${spaflow.security.audit.outbox.batch-size:20}")
            int batchSize,

            @Value("${spaflow.security.audit.outbox.max-attempts:10}")
            int maxAttempts,

            @Value("${spaflow.security.audit.outbox.initial-backoff:PT5S}")
            Duration initialBackoff,

            @Value("${spaflow.security.audit.outbox.max-backoff:PT15M}")
            Duration maxBackoff

    ) {

        return new SecurityAuditOutboxPolicy(
                batchSize,
                maxAttempts,
                initialBackoff,
                maxBackoff
        );
    }
}
