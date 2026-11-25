package com.spaflow.customer.adapter.out.notification.sms;

import org.springframework.stereotype.Component;

@Component
public class OtpSmsTemplate {

    public String body(String code) {

        if (code == null ||
                !code.matches("[0-9]{6}")) {

            throw new IllegalArgumentException(
                    "Invalid OTP code"
            );
        }

        return """
                SpaFlow: seu codigo de verificacao e %s. Nao compartilhe este codigo.
                """.formatted(code).strip();
    }
}
