package com.spaflow.identity.domain.model;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record SecurityAuditOutboxEvent(

        SecurityAuditEvent event,

        SecurityAuditOutboxStatus status,

        int attempts,

        int maxAttempts,

        Instant nextAttemptAt,

        Instant occurredAt,

        Instant createdAt,

        Instant processedAt,

        String lastErrorCode

) {

    public SecurityAuditOutboxEvent {

        Objects.requireNonNull(event, "Evento obrigatório.");

        Objects.requireNonNull(status, "Status obrigatório.");

        Objects.requireNonNull(
                occurredAt,
                "Horário do evento obrigatório."
        );

        Objects.requireNonNull(
                createdAt,
                "Horário de criação obrigatório."
        );

        if (!supports(event.eventType())) {

            throw new IllegalArgumentException(
                    "Tipo de evento incompatível com a outbox."
            );
        }

        if (maxAttempts < 1 || maxAttempts > 100) {

            throw new IllegalArgumentException(
                    "Limite de tentativas inválido."
            );
        }

        if (attempts < 0 || attempts > maxAttempts) {

            throw new IllegalArgumentException(
                    "Quantidade de tentativas inválida."
            );
        }

        if (occurredAt.isAfter(createdAt)) {

            throw new IllegalArgumentException(
                    "Evento posterior à sua criação."
            );
        }

        if (nextAttemptAt != null
                && nextAttemptAt.isBefore(createdAt)) {

            throw new IllegalArgumentException(
                    "Próxima tentativa anterior à criação."
            );
        }

        if (processedAt != null
                && processedAt.isBefore(createdAt)) {

            throw new IllegalArgumentException(
                    "Processamento anterior à criação."
            );
        }

        if (lastErrorCode != null
                && !lastErrorCode.matches(
                "[A-Z][A-Z0-9_]{0,99}"
        )) {

            throw new IllegalArgumentException(
                    "Código de erro inválido."
            );
        }

        boolean validState = switch (status) {

            case PENDING ->
                    attempts == 0
                            && nextAttemptAt != null
                            && processedAt == null
                            && lastErrorCode == null;

            case RETRY ->
                    attempts > 0
                            && attempts < maxAttempts
                            && nextAttemptAt != null
                            && processedAt == null
                            && lastErrorCode != null;

            case PROCESSED ->
                    attempts > 0
                            && nextAttemptAt == null
                            && processedAt != null
                            && lastErrorCode == null;

            case FAILED ->
                    attempts == maxAttempts
                            && nextAttemptAt == null
                            && processedAt == null
                            && lastErrorCode != null;
        };

        if (!validState) {

            throw new IllegalArgumentException(
                    "Estado inconsistente do evento da outbox."
            );
        }
    }

    public UUID id() {

        return event.id();
    }

    public static boolean supports(
            SecurityAuditEventType eventType
    ) {

        Objects.requireNonNull(eventType);

        return switch (eventType) {

            case REFRESH_REUSE_DETECTED,
                 SESSION_FAMILY_REVOKED,
                 LOGOUT_SUCCESS -> true;

            default -> false;
        };
    }

    public boolean canProcessAt(Instant now) {

        Objects.requireNonNull(now);

        return (
                status == SecurityAuditOutboxStatus.PENDING
                        || status == SecurityAuditOutboxStatus.RETRY
        )
                && attempts < maxAttempts
                && nextAttemptAt != null
                && !nextAttemptAt.isAfter(now);
    }

    @Override
    public String toString() {

        return "SecurityAuditOutboxEvent[" +
                "id=" + id() +
                ", eventType=" + event.eventType() +
                ", status=" + status +
                ", attempts=" + attempts +
                ", maxAttempts=" + maxAttempts +
                ", nextAttemptAt=" + nextAttemptAt +
                ", occurredAt=" + occurredAt +
                ", createdAt=" + createdAt +
                ", processedAt=" + processedAt +
                ", lastErrorCode=" + lastErrorCode +
                "]";
    }
}
