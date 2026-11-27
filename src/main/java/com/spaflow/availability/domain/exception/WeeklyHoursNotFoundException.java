package com.spaflow.availability.domain.exception;

public class WeeklyHoursNotFoundException extends RuntimeException {

    public WeeklyHoursNotFoundException() {
        super("Expediente não encontrado.");
    }
}
