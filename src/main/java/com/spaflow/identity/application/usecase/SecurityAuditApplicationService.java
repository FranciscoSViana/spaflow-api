package com.spaflow.identity.application.usecase;

import com.spaflow.identity.application.port.in.SecurityRequestContext;
import com.spaflow.identity.application.port.out.SecurityAuditPort;
import com.spaflow.identity.domain.model.SecurityAuditEvent;
import com.spaflow.identity.domain.model.SecurityAuditEventType;
import com.spaflow.identity.domain.model.SecurityAuditOutcome;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.UUID;

@Service
public class SecurityAuditApplicationService {

    private final SecurityAuditPort auditPort;

    public SecurityAuditApplicationService(
            SecurityAuditPort auditPort
    ) {
        this.auditPort = auditPort;
    }

    @Transactional(
            propagation = Propagation.MANDATORY
    )
    public void recordInCurrentTransaction(
            UUID userId,
            UUID tenantId,
            SecurityAuditEventType eventType,
            SecurityAuditOutcome outcome,
            SecurityRequestContext context
    ) {

        persist(
                userId,
                tenantId,
                eventType,
                outcome,
                context
        );
    }

    @Transactional(
            propagation = Propagation.REQUIRES_NEW
    )
    public void recordIndependentFailure(
            SecurityAuditEventType eventType,
            SecurityRequestContext context
    ) {

        persist(
                null,
                null,
                eventType,
                SecurityAuditOutcome.FAILURE,
                context
        );
    }

    private void persist(
            UUID userId,
            UUID tenantId,
            SecurityAuditEventType eventType,
            SecurityAuditOutcome outcome,
            SecurityRequestContext context
    ) {

        Objects.requireNonNull(context);

        SecurityAuditEvent event =
                new SecurityAuditEvent(
                        UUID.randomUUID(),
                        userId,
                        tenantId,
                        eventType,
                        outcome,
                        context.ipAddress(),
                        context.userAgent()
                );

        auditPort.record(event);
    }
}
