package com.spaflow.availability.domain.exception;

public class WeeklyHoursOverlapException extends RuntimeException {

    public WeeklyHoursOverlapException() {
        super("Já existe expediente sobreposto.");
    }

    public WeeklyHoursOverlapException(Throwable cause) {
        super("Já existe expediente sobreposto.", cause);
    }
}
