package com.spaflow.identity.domain.model;

import java.util.Objects;
import java.util.UUID;

public record SecurityAuditEvent(
        UUID id,
        UUID userId,
        UUID tenantId,
        SecurityAuditEventType eventType,
        SecurityAuditOutcome outcome,
        String ipAddress,
        String userAgent
) {

    public SecurityAuditEvent {

        Objects.requireNonNull(
                id,
                "ID do evento obrigatório."
        );

        Objects.requireNonNull(
                eventType,
                "Tipo do evento obrigatório."
        );

        Objects.requireNonNull(
                outcome,
                "Resultado do evento obrigatório."
        );

        SecurityAuditOutcome expectedOutcome =
                switch (eventType) {

                    case LOGIN_SUCCESS,
                         REFRESH_SUCCESS,
                         LOGOUT_SUCCESS,
                         SESSION_FAMILY_REVOKED -> SecurityAuditOutcome.SUCCESS;

                    case LOGIN_FAILURE,
                         REFRESH_FAILURE,
                         REFRESH_REUSE_DETECTED,
                         REFRESH_SESSION_EXPIRED,
                         REFRESH_FAMILY_EXPIRED -> SecurityAuditOutcome.FAILURE;
                };

        if (outcome != expectedOutcome) {

            throw new IllegalArgumentException(
                    "Resultado incompatível com o evento."
            );
        }
    }

    @Override
    public String toString() {

        return "SecurityAuditEvent[" +
                "id=" + id +
                ", userId=" + userId +
                ", tenantId=" + tenantId +
                ", eventType=" + eventType +
                ", outcome=" + outcome +
                ", ipAddress=REDACTED" +
                ", userAgent=REDACTED" +
                "]";
    }
}
