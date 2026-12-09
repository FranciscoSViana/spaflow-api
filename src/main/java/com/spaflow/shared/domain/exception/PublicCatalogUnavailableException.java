package com.spaflow.shared.domain.exception;

import java.util.Objects;

public final class PublicCatalogUnavailableException
        extends IllegalArgumentException {

    public enum Reason {

        SERVICE_OR_PROFESSIONAL_UNAVAILABLE(
                "Serviço ou profissional indisponível."
        ),

        SERVICE_UNAVAILABLE(
                "Serviço indisponível."
        ),

        SERVICE_NOT_PUBLICLY_AVAILABLE(
                "Serviço indisponível para agendamento público."
        ),

        PROFESSIONAL_NOT_PUBLICLY_AVAILABLE(
                "Profissional indisponível para agendamento público."
        );

        private final String publicMessage;

        Reason(String publicMessage) {
            this.publicMessage = publicMessage;
        }

        public String publicMessage() {
            return publicMessage;
        }
    }

    private final Reason reason;

    public PublicCatalogUnavailableException(Reason reason) {

        super(
                Objects.requireNonNull(reason, "Motivo obrigatório.")
                        .publicMessage()
        );

        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
