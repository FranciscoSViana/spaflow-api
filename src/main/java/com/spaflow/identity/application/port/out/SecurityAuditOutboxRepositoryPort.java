package com.spaflow.identity.application.port.out;

import com.spaflow.identity.domain.model.SecurityAuditEvent;
import com.spaflow.identity.domain.model.SecurityAuditOutboxPolicy;

public interface SecurityAuditOutboxRepositoryPort {

    void enqueue(
            SecurityAuditEvent event,
            int maxAttempts
    );

    boolean processNext(
            SecurityAuditOutboxPolicy policy
    );
}
