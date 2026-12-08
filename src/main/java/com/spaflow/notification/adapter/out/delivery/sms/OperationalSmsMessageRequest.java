package com.spaflow.notification.adapter.out.delivery.sms;

public record OperationalSmsMessageRequest(

        String to,

        String message

) {

    @Override
    public String toString() {

        return "OperationalSmsMessageRequest[REDACTED]";
    }
}
