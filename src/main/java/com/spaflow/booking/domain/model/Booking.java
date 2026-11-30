package com.spaflow.booking.domain.model;

import com.spaflow.shared.domain.policy.ServiceDurationPolicy;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record Booking(
        UUID id,
        UUID tenantId,
        UUID customerId,
        UUID professionalId,
        UUID serviceId,

        Instant start,
        Instant end,

        Instant occupiedStart,
        Instant occupiedEnd,

        BookingStatus status,

        String serviceNameSnapshot,
        int durationMinutesSnapshot,
        int bufferBeforeMinutesSnapshot,
        int bufferAfterMinutesSnapshot,
        BigDecimal priceSnapshot,

        String customerMessage,

        Instant expiresAt,
        Instant createdAt,
        Instant updatedAt,

        long scheduleRevision
) {

    public Booking {
        Objects.requireNonNull(id, "ID obrigatório.");
        Objects.requireNonNull(tenantId, "Tenant obrigatório.");
        Objects.requireNonNull(customerId, "Cliente obrigatório.");
        Objects.requireNonNull(
                professionalId,
                "Profissional obrigatório."
        );
        Objects.requireNonNull(serviceId, "Serviço obrigatório.");

        Objects.requireNonNull(start, "Início obrigatório.");
        Objects.requireNonNull(end, "Fim obrigatório.");
        Objects.requireNonNull(
                occupiedStart,
                "Início da ocupação obrigatório."
        );
        Objects.requireNonNull(
                occupiedEnd,
                "Fim da ocupação obrigatório."
        );

        Objects.requireNonNull(status, "Status obrigatório.");
        Objects.requireNonNull(
                serviceNameSnapshot,
                "Nome do serviço obrigatório."
        );
        Objects.requireNonNull(
                priceSnapshot,
                "Preço obrigatório."
        );

        if (!start.isBefore(end)) {
            throw new IllegalArgumentException(
                    "O início deve ser anterior ao fim."
            );
        }

        if (occupiedStart.isAfter(start)
                || occupiedEnd.isBefore(end)
                || !occupiedStart.isBefore(occupiedEnd)) {
            throw new IllegalArgumentException(
                    "Intervalo de ocupação inválido."
            );
        }

        if (!ServiceDurationPolicy.isValidDuration(
                durationMinutesSnapshot
        )) {

            throw new IllegalArgumentException(
                    "Duração do serviço inválida."
            );
        }

        if (!ServiceDurationPolicy.isValidBuffer(
                bufferBeforeMinutesSnapshot
        )) {

            throw new IllegalArgumentException(
                    ServiceDurationPolicy.bufferValidationMessage(
                            "Buffer anterior"
                    )
            );
        }

        if (!ServiceDurationPolicy.isValidBuffer(
                bufferAfterMinutesSnapshot
        )) {

            throw new IllegalArgumentException(
                    ServiceDurationPolicy.bufferValidationMessage(
                            "Buffer posterior"
                    )
            );
        }

        if (priceSnapshot.signum() < 0) {
            throw new IllegalArgumentException(
                    "Preço não pode ser negativo."
            );
        }

        if (scheduleRevision < 0) {
            throw new IllegalArgumentException(
                    "A revisão do horário não pode ser negativa."
            );
        }
    }

    public Booking(
            UUID id,
            UUID tenantId,
            UUID customerId,
            UUID professionalId,
            UUID serviceId,
            Instant start,
            Instant end,
            Instant occupiedStart,
            Instant occupiedEnd,
            BookingStatus status,
            String serviceNameSnapshot,
            int durationMinutesSnapshot,
            int bufferBeforeMinutesSnapshot,
            int bufferAfterMinutesSnapshot,
            BigDecimal priceSnapshot,
            String customerMessage,
            Instant expiresAt,
            Instant createdAt,
            Instant updatedAt
    ) {
        this(
                id,
                tenantId,
                customerId,
                professionalId,
                serviceId,
                start,
                end,
                occupiedStart,
                occupiedEnd,
                status,
                serviceNameSnapshot,
                durationMinutesSnapshot,
                bufferBeforeMinutesSnapshot,
                bufferAfterMinutesSnapshot,
                priceSnapshot,
                customerMessage,
                expiresAt,
                createdAt,
                updatedAt,
                0L
        );
    }

    public Booking confirm(Instant now) {
        if (!status.canConfirm()) {
            throw new IllegalStateException(
                    "Somente agendamentos pendentes podem ser confirmados."
            );
        }

        return withStatus(BookingStatus.CONFIRMED, now);
    }

    public Booking cancel(Instant now) {
        if (!status.canCancel()) {
            throw new IllegalStateException(
                    "Este agendamento não pode ser cancelado."
            );
        }

        return withStatus(BookingStatus.CANCELLED, now);
    }

    public Booking complete(Instant now) {
        if (!status.canComplete()) {
            throw new IllegalStateException(
                    "Somente agendamentos confirmados podem ser concluídos."
            );
        }

        return withStatus(BookingStatus.COMPLETED, now);
    }

    public Booking markNoShow(Instant now) {
        if (!status.canMarkNoShow()) {
            throw new IllegalStateException(
                    "Somente agendamentos confirmados podem ser marcados como ausência."
            );
        }

        return withStatus(BookingStatus.NO_SHOW, now);
    }

    public Booking reschedule(Instant newStart, Instant now) {

        Objects.requireNonNull(
                newStart,
                "Novo início obrigatório."
        );

        Objects.requireNonNull(
                now,
                "Data da alteração obrigatória."
        );

        if (status != BookingStatus.PENDING_CONFIRMATION
                && status != BookingStatus.CONFIRMED) {

            throw new IllegalStateException(
                    "O status atual não permite reagendamento."
            );
        }

        if (!newStart.isAfter(now)) {
            throw new IllegalArgumentException(
                    "O novo horário deve estar no futuro."
            );
        }

        if (newStart.equals(start)) {
            throw new IllegalArgumentException(
                    "O novo horário deve ser diferente do atual."
            );
        }

        Instant newEnd = newStart.plusSeconds(
                Math.multiplyExact(
                        durationMinutesSnapshot,
                        60L
                )
        );

        Instant newOccupiedStart = newStart.minusSeconds(
                Math.multiplyExact(
                        bufferBeforeMinutesSnapshot,
                        60L
                )
        );

        Instant newOccupiedEnd = newEnd.plusSeconds(
                Math.multiplyExact(
                        bufferAfterMinutesSnapshot,
                        60L
                )
        );

        return new Booking(
                id,
                tenantId,
                customerId,
                professionalId,
                serviceId,
                newStart,
                newEnd,
                newOccupiedStart,
                newOccupiedEnd,
                status,
                serviceNameSnapshot,
                durationMinutesSnapshot,
                bufferBeforeMinutesSnapshot,
                bufferAfterMinutesSnapshot,
                priceSnapshot,
                customerMessage,
                expiresAt,
                createdAt,
                now,
                Math.incrementExact(scheduleRevision)
        );
    }

    private Booking withStatus(BookingStatus newStatus, Instant now) {
        return new Booking(
                id,
                tenantId,
                customerId,
                professionalId,
                serviceId,
                start,
                end,
                occupiedStart,
                occupiedEnd,
                newStatus,
                serviceNameSnapshot,
                durationMinutesSnapshot,
                bufferBeforeMinutesSnapshot,
                bufferAfterMinutesSnapshot,
                priceSnapshot,
                customerMessage,
                expiresAt,
                createdAt,
                now,
                scheduleRevision
        );
    }
}
