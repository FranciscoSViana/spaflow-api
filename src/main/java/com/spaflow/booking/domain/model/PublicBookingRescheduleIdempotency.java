package com.spaflow.booking.domain.model;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record PublicBookingRescheduleIdempotency(
        UUID tenantId,
        UUID bookingId,
        UUID idempotencyKey,
        String requestHash,
        Instant resultStart,
        Instant resultEnd,
        BookingStatus resultStatus,
        long resultScheduleRevision,
        boolean resultCanCancel,
        boolean resultCanReschedule,
        Instant createdAt
) {

    public PublicBookingRescheduleIdempotency {

        Objects.requireNonNull(
                tenantId,
                "Tenant obrigatório."
        );

        Objects.requireNonNull(
                bookingId,
                "Agendamento obrigatório."
        );

        Objects.requireNonNull(
                idempotencyKey,
                "Chave de idempotência obrigatória."
        );

        Objects.requireNonNull(
                requestHash,
                "Hash da solicitação obrigatório."
        );

        Objects.requireNonNull(
                resultStart,
                "Horário inicial obrigatório."
        );

        Objects.requireNonNull(
                resultEnd,
                "Horário final obrigatório."
        );

        Objects.requireNonNull(
                resultStatus,
                "Status obrigatório."
        );


        Objects.requireNonNull(
                createdAt,
                "Data de criação obrigatória."
        );

        if (!requestHash.matches("^[0-9a-f]{64}$")) {

            throw new IllegalArgumentException(
                    "Hash da solicitação inválido."
            );
        }

        if (!resultEnd.isAfter(resultStart)) {

            throw new IllegalArgumentException(
                    "Intervalo do reagendamento inválido."
            );
        }

        if (!resultStatus.occupiesSchedule()) {

            throw new IllegalArgumentException(
                    "Status inválido para resultado de reagendamento."
            );
        }

        if (resultScheduleRevision < 0) {
            throw new IllegalArgumentException(
                    "A revisão do resultado não pode ser negativa."
            );
        }
    }

    public boolean matchesRequest(String hash) {

        return requestHash.equals(hash);
    }

    public PublicBookingActions actions() {

        return new PublicBookingActions(
                resultCanCancel,
                resultCanReschedule
        );
    }
}
