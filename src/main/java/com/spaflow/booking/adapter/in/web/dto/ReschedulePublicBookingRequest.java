package com.spaflow.booking.adapter.in.web.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public record ReschedulePublicBookingRequest(

        @NotNull(
                message = "O horário original é obrigatório."
        )
        Instant expectedStart,

        @NotNull(
                message = "A revisão original é obrigatória."
        )
        @PositiveOrZero(
                message = "A revisão original não pode ser negativa."
        )
        Long expectedScheduleRevision,

        @NotNull(
                message = "O novo horário é obrigatório."
        )
        Instant start,

        @Size(
                max = 500,
                message = "O motivo deve conter até 500 caracteres."
        )
        String reason

) {

    @Override
    public String toString() {

        return "ReschedulePublicBookingRequest["
                + "expectedStart=" + expectedStart
                + ", expectedScheduleRevision="
                + expectedScheduleRevision
                + ", start=" + start
                + ", reason=[REDACTED]]";
    }
}
