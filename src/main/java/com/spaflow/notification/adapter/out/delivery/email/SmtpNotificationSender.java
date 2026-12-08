package com.spaflow.notification.adapter.out.delivery.email;

import com.spaflow.customer.adapter.out.notification.email.SmtpFailureClassifier;
import com.spaflow.notification.adapter.out.delivery.NotificationProviderFailureMapper;
import com.spaflow.notification.application.port.out.NotificationChannelSender;
import com.spaflow.notification.application.port.out.NotificationDeliveryException;
import com.spaflow.notification.domain.model.NotificationChannel;
import com.spaflow.notification.domain.model.NotificationMessage;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

import java.util.Objects;
import java.util.UUID;

@Component
@ConditionalOnProperty(
        prefix = "spaflow.notification.delivery.email",
        name = "enabled",
        havingValue = "true"
)
public class SmtpNotificationSender
        implements NotificationChannelSender {

    private final JavaMailSender mailSender;

    private final SmtpFailureClassifier failureClassifier;

    private final String from;

    public SmtpNotificationSender(
            JavaMailSender mailSender,
            SmtpFailureClassifier failureClassifier,

            @Value("${spaflow.notification.delivery.email.from}")
            String from
    ) {

        if (!isValidAddress(from)) {

            throw new IllegalArgumentException(
                    "Invalid notification email sender configuration"
            );
        }

        this.mailSender =
                Objects.requireNonNull(mailSender);

        this.failureClassifier =
                Objects.requireNonNull(failureClassifier);

        this.from = from;
    }

    @Override
    public NotificationChannel channel() {

        return NotificationChannel.EMAIL;
    }

    @Override
    public void send(
            UUID tenantId,
            UUID notificationId,
            NotificationMessage notification
    ) {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(notificationId);
        Objects.requireNonNull(notification);

        if (notification.channel() != channel()) {

            throw NotificationDeliveryException
                    .permanentFailure(
                            "EMAIL_INVALID_CHANNEL"
                    );
        }

        if (!isValidAddress(notification.destination())) {

            throw NotificationDeliveryException
                    .permanentFailure(
                            "EMAIL_INVALID_DESTINATION"
                    );
        }

        SimpleMailMessage message =
                new SimpleMailMessage();

        message.setFrom(from);
        message.setTo(notification.destination());
        message.setSubject(notification.subject());
        message.setText(notification.body());

        try {

            mailSender.send(message);

        } catch (MailException exception) {

            throw NotificationProviderFailureMapper.map(
                    failureClassifier.classify(exception)
            );
        }
    }

    private static boolean isValidAddress(
            String value
    ) {

        if (value == null
                || value.isBlank()
                || value.length() > 254
                || value.contains("\r")
                || value.contains("\n")) {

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
