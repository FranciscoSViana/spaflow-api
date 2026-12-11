package com.spaflow.identity.adapter.out.email;

import com.spaflow.identity.application.port.out.CustomerIdentityEmailSenderPort;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

@Component
public class SmtpCustomerIdentityEmailSender
        implements CustomerIdentityEmailSenderPort {

    private final ObjectProvider<JavaMailSender> mailSenderProvider;

    private final String from;

    public SmtpCustomerIdentityEmailSender(
            ObjectProvider<JavaMailSender> mailSenderProvider,
            @Value("${spaflow.identity.email.from:}")
            String from
    ) {

        this.mailSenderProvider = mailSenderProvider;
        this.from = from;
    }

    @Override
    public void send(
            String destination,
            String subject,
            String body
    ) {

        if (from == null || from.isBlank()) {

            throw new IllegalStateException(
                    "Remetente de identidade não configurado."
            );
        }

        JavaMailSender sender =
                mailSenderProvider.getIfAvailable();

        if (sender == null) {

            throw new IllegalStateException(
                    "Serviço SMTP indisponível."
            );
        }

        SimpleMailMessage message =
                new SimpleMailMessage();

        message.setFrom(from);
        message.setTo(destination);
        message.setSubject(subject);
        message.setText(body);

        sender.send(message);
    }
}
