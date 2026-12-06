package com.spaflow.identity.application.usecase;

import com.spaflow.identity.application.port.in.SecurityRequestContext;
import com.spaflow.identity.application.port.out.SecurityAuditPort;
import com.spaflow.identity.domain.model.SecurityAuditEvent;
import com.spaflow.identity.domain.model.SecurityAuditEventType;
import com.spaflow.identity.domain.model.SecurityAuditOutboxEvent;
import com.spaflow.identity.domain.model.SecurityAuditOutcome;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.UUID;

@Service
public class SecurityAuditApplicationService {

    private final SecurityAuditPort auditPort;

    private final SecurityAuditOutboxApplicationService outbox;

    public SecurityAuditApplicationService(
            SecurityAuditPort auditPort,
            SecurityAuditOutboxApplicationService outbox
    ) {

        this.auditPort = Objects.requireNonNull(auditPort);

        this.outbox = Objects.requireNonNull(outbox);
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

        SecurityAuditEvent event = createEvent(
                userId,
                tenantId,
                eventType,
                outcome,
                context
        );

        if (SecurityAuditOutboxEvent.supports(eventType)) {

            outbox.enqueue(event);

            return;
        }

        auditPort.record(event);
    }

    @Transactional(
            propagation = Propagation.REQUIRES_NEW
    )
    public void recordIndependentFailure(
            SecurityAuditEventType eventType,
            SecurityRequestContext context
    ) {

        if (SecurityAuditOutboxEvent.supports(eventType)) {

            throw new IllegalArgumentException(
                    "Eventos de revogação devem ser registrados "
                            + "na transação de negócio."
            );
        }

        SecurityAuditEvent event = createEvent(
                null,
                null,
                eventType,
                SecurityAuditOutcome.FAILURE,
                context
        );

        auditPort.record(event);
    }

    private SecurityAuditEvent createEvent(
            UUID userId,
            UUID tenantId,
            SecurityAuditEventType eventType,
            SecurityAuditOutcome outcome,
            SecurityRequestContext context
    ) {

        Objects.requireNonNull(context, "context");

        return new SecurityAuditEvent(
                UUID.randomUUID(),
                userId,
                tenantId,
                eventType,
                outcome,
                context.ipAddress(),
                context.userAgent()
        );
    }
}
