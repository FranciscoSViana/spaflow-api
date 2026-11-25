package com.spaflow.customer.application.port.out;

public interface EmailOtpSender {

    void send(String email, String code);
}
