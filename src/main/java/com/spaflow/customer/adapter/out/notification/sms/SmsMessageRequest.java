package com.spaflow.customer.adapter.out.notification.sms;

public record SmsMessageRequest(

        String to,

        String message

) {

    @Override
    public String toString() {

        return "SmsMessageRequest[REDACTED]";
    }
}
