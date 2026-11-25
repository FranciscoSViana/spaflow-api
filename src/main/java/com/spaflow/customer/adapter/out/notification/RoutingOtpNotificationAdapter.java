package com.spaflow.customer.adapter.out.notification;

import com.spaflow.customer.application.port.out.EmailOtpSender;
import com.spaflow.customer.application.port.out.OtpNotificationPort;
import com.spaflow.customer.application.port.out.SmsOtpSender;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(
        prefix = "spaflow.public-booking.verification.outbox",
        name = "enabled",
        havingValue = "true"
)
public class RoutingOtpNotificationAdapter
        implements OtpNotificationPort {

    private final EmailOtpSender emailSender;
    private final SmsOtpSender smsSender;

    public RoutingOtpNotificationAdapter(
            EmailOtpSender emailSender,
            SmsOtpSender smsSender
    ) {

        this.emailSender = emailSender;
        this.smsSender = smsSender;
    }

    @Override
    public void sendEmail(String email, String code) {

        emailSender.send(email, code);
    }

    @Override
    public void sendSms(String phone, String code) {

        smsSender.send(phone, code);
    }
}
