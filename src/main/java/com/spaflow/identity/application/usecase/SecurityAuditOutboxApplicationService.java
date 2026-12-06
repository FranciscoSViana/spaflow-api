package com.spaflow.identity.application.usecase;

import com.spaflow.identity.application.port.out.SecurityAuditOutboxRepositoryPort;
import com.spaflow.identity.domain.model.SecurityAuditEvent;
import com.spaflow.identity.domain.model.SecurityAuditOutboxEvent;
import com.spaflow.identity.domain.model.SecurityAuditOutboxPolicy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;

@Service
public class SecurityAuditOutboxApplicationService {

    private final SecurityAuditOutboxRepositoryPort repository;

    private final SecurityAuditOutboxPolicy policy;

    public SecurityAuditOutboxApplicationService(
            SecurityAuditOutboxRepositoryPort repository,
            SecurityAuditOutboxPolicy policy
    ) {

        this.repository = repository;
        this.policy = policy;
    }

    @Transactional(
            propagation = Propagation.MANDATORY
    )
    public void enqueue(SecurityAuditEvent event) {

        Objects.requireNonNull(event, "event");

        if (!SecurityAuditOutboxEvent.supports(
                event.eventType()
        )) {

            throw new IllegalArgumentException(
                    "Tipo de evento incompatível com a outbox."
            );
        }

        repository.enqueue(
                event,
                policy.maxAttempts()
        );
    }
}
