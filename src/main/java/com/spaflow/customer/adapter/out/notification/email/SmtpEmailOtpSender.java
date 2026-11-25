package com.spaflow.customer.adapter.out.notification.email;

import com.spaflow.customer.application.port.out.EmailOtpSender;
import com.spaflow.customer.application.port.out.NotificationProviderException;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(
        prefix = "spaflow.public-booking.verification.outbox",
        name = "enabled",
        havingValue = "true"
)
public class SmtpEmailOtpSender implements EmailOtpSender {

    private final JavaMailSender mailSender;
    private final OtpEmailTemplate template;
    private final SmtpFailureClassifier failureClassifier;
    private final String from;

    public SmtpEmailOtpSender(
            JavaMailSender mailSender,
            OtpEmailTemplate template,
            SmtpFailureClassifier failureClassifier,

            @Value("${spaflow.public-booking.verification.notification.email.from}")
            String from
    ) {

        this.mailSender = mailSender;
        this.template = template;
        this.failureClassifier = failureClassifier;

        if (!isValidAddress(from)) {

            throw new IllegalArgumentException(
                    "Invalid OTP email sender configuration"
            );
        }

        this.from = from;
    }

    @Override
    public void send(String email, String code) {

        if (!isValidAddress(email)) {

            throw NotificationProviderException
                    .permanentFailure(
                            "EMAIL_INVALID_DESTINATION"
                    );
        }

        if (code == null || !code.matches("[0-9]{6}")) {

            throw NotificationProviderException
                    .permanentFailure("EMAIL_INVALID_OTP");
        }

        SimpleMailMessage message = new SimpleMailMessage();

        message.setFrom(from);
        message.setTo(email);
        message.setSubject(template.subject());
        message.setText(template.body(code));

        try {

            mailSender.send(message);

        } catch (MailException exception) {

            throw failureClassifier.classify(exception);
        }
    }

    private static boolean isValidAddress(String value) {

        if (value == null ||
                value.isBlank() ||
                value.length() > 254 ||
                value.contains("\r") ||
                value.contains("\n")) {

            return false;
        }

        try {

            InternetAddress address =
                    new InternetAddress(value, true);

            address.validate();

            return !address.isGroup()
                    && address.getPersonal() == null
                    && value.equals(address.getAddress());

        } catch (AddressException exception) {

            return false;
        }
    }
}
