package com.spaflow.customer.application.port.out;

import com.spaflow.customer.domain.model.VerificationChannel;

public interface OtpNotificationPort {

    void sendEmail(String email, String code);

    void sendSms(String phone, String code);

    default void send(
            VerificationChannel channel,
            String destination,
            String code
    ) {
        switch (channel) {
            case EMAIL -> sendEmail(destination, code);
            case SMS -> sendSms(destination, code);
        }
    }
}
