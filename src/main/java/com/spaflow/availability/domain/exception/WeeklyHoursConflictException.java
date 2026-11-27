package com.spaflow.availability.domain.exception;

public class WeeklyHoursConflictException extends RuntimeException {

    public WeeklyHoursConflictException() {
        super("Não foi possível concluir a alteração do expediente.");
    }
}
