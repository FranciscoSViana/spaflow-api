package com.spaflow.availability.domain.exception;

import java.util.Objects;

public final class TimeBlockMutationConflictException
        extends RuntimeException {

    public enum Reason {

        ALREADY_CANCELLED(
                "O bloqueio está cancelado."
        ),

        ALREADY_ENDED(
                "O bloqueio já foi encerrado."
        ),

        ALREADY_STARTED(
                "O bloqueio já foi iniciado."
        ),

        INVALID_NEW_PERIOD(
                "O novo período deve estar no futuro."
        ),

        CONCURRENT_MODIFICATION(
                "Não foi possível concluir a alteração do bloqueio."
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

    public TimeBlockMutationConflictException(
            Reason reason
    ) {
        super(
                Objects.requireNonNull(reason)
                        .publicMessage()
        );

        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
