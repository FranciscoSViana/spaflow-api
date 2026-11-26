package com.spaflow.booking.domain.model;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record BookingRescheduleHistory(
        UUID id,
        UUID tenantId,
        UUID bookingId,
        Instant previousStartAt,
        Instant previousEndAt,
        Instant newStartAt,
        Instant newEndAt,
        UUID changedBy,
        String reason,
        Instant changedAt,
        BookingActorType actorType,
        UUID actorCustomerId
) {

    public BookingRescheduleHistory {

        Objects.requireNonNull(
                id,
                "ID obrigatório."
        );

        Objects.requireNonNull(
                tenantId,
                "Tenant obrigatório."
        );

        Objects.requireNonNull(
                bookingId,
                "Agendamento obrigatório."
        );

        Objects.requireNonNull(
                previousStartAt,
                "Início anterior obrigatório."
        );

        Objects.requireNonNull(
                previousEndAt,
                "Fim anterior obrigatório."
        );

        Objects.requireNonNull(
                newStartAt,
                "Novo início obrigatório."
        );

        Objects.requireNonNull(
                newEndAt,
                "Novo fim obrigatório."
        );

        Objects.requireNonNull(
                changedAt,
                "Data da alteração obrigatória."
        );

        if (!previousStartAt.isBefore(previousEndAt)) {

            throw new IllegalArgumentException(
                    "Intervalo anterior inválido."
            );
        }

        if (!newStartAt.isBefore(newEndAt)) {

            throw new IllegalArgumentException(
                    "Novo intervalo inválido."
            );
        }

        if (previousStartAt.equals(newStartAt)) {

            throw new IllegalArgumentException(
                    "O novo horário deve ser diferente do anterior."
            );
        }

        if (reason != null && reason.length() > 500) {

            throw new IllegalArgumentException(
                    "Motivo deve possuir até 500 caracteres."
            );
        }

        // Reutiliza as invariantes de identidade do ator.
        new BookingActor(
                actorType,
                changedBy,
                actorCustomerId
        );
    }

    /**
     * Construtor de compatibilidade para operações
     * e testes existentes.
     */
    public BookingRescheduleHistory(
            UUID id,
            UUID tenantId,
            UUID bookingId,
            Instant previousStartAt,
            Instant previousEndAt,
            Instant newStartAt,
            Instant newEndAt,
            UUID changedBy,
            String reason,
            Instant changedAt
    ) {

        this(
                id,
                tenantId,
                bookingId,
                previousStartAt,
                previousEndAt,
                newStartAt,
                newEndAt,
                changedBy,
                reason,
                changedAt,
                BookingActor.legacy(changedBy).type(),
                null
        );
    }

    public BookingActor actor() {

        return new BookingActor(
                actorType,
                changedBy,
                actorCustomerId
        );
    }
}
