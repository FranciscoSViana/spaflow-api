package com.spaflow.booking.domain.exception;

public class BookingNotFoundException extends RuntimeException {

    public BookingNotFoundException() {
        super("Agendamento não encontrado.");
    }
}
