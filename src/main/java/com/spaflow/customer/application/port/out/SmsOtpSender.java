package com.spaflow.customer.application.port.out;

public interface SmsOtpSender {

    void send(String phone, String code);
}
