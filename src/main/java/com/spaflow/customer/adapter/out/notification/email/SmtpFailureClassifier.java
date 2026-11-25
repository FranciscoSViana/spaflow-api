package com.spaflow.customer.adapter.out.notification.email;

import com.spaflow.customer.application.port.out.NotificationProviderException;
import jakarta.mail.MessagingException;
import org.eclipse.angus.mail.smtp.SMTPAddressFailedException;
import org.eclipse.angus.mail.smtp.SMTPSendFailedException;
import org.springframework.mail.*;
import org.springframework.stereotype.Component;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

@Component
public class SmtpFailureClassifier {

    public NotificationProviderException classify(
            MailException exception
    ) {

        if (exception instanceof MailAuthenticationException) {

            return NotificationProviderException
                    .permanentFailure("EMAIL_AUTH_FAILED");
        }

        if (exception instanceof MailParseException ||
                exception instanceof MailPreparationException) {

            return NotificationProviderException
                    .permanentFailure("EMAIL_INVALID_MESSAGE");
        }

        var causes = new ArrayDeque<Throwable>();

        Set<Throwable> visited =
                Collections.newSetFromMap(
                        new IdentityHashMap<>()
                );

        causes.add(exception);

        boolean temporary = false;
        boolean rejected = false;
        boolean timeout = false;
        boolean connectionFailed = false;

        while (!causes.isEmpty()) {

            Throwable current = causes.removeFirst();

            if (!visited.add(current)) {
                continue;
            }

            if (current instanceof
                    jakarta.mail.AuthenticationFailedException) {

                return NotificationProviderException
                        .permanentFailure("EMAIL_AUTH_FAILED");
            }

            if (current instanceof SocketTimeoutException) {
                timeout = true;
            }

            if (current instanceof ConnectException ||
                    current instanceof UnknownHostException) {

                connectionFailed = true;
            }

            int smtpCode = smtpCode(current);

            if (smtpCode >= 400 && smtpCode < 500) {
                temporary = true;
            }

            if (smtpCode >= 500 && smtpCode < 600) {
                rejected = true;
            }

            if (current.getCause() != null) {

                causes.addLast(current.getCause());
            }

            if (current instanceof MessagingException messaging) {

                if (messaging.getNextException() != null) {

                    causes.addLast(
                            messaging.getNextException()
                    );
                }
            }

            if (current instanceof MailSendException sendException) {

                for (Exception failure :
                        sendException.getFailedMessages().values()) {

                    if (failure != null) {
                        causes.addLast(failure);
                    }
                }
            }
        }

        if (rejected) {

            return NotificationProviderException
                    .permanentFailure("EMAIL_SMTP_REJECTED");
        }

        if (temporary) {

            return NotificationProviderException
                    .transientFailure("EMAIL_SMTP_TEMPORARY");
        }

        if (timeout) {

            return NotificationProviderException
                    .transientFailure("EMAIL_TIMEOUT");
        }

        if (connectionFailed) {

            return NotificationProviderException
                    .transientFailure("EMAIL_CONNECTION_FAILED");
        }

        return NotificationProviderException
                .transientFailure("EMAIL_PROVIDER_ERROR");
    }

    private int smtpCode(Throwable exception) {

        if (exception instanceof
                SMTPAddressFailedException addressFailure) {

            return addressFailure.getReturnCode();
        }

        if (exception instanceof
                SMTPSendFailedException sendFailure) {

            return sendFailure.getReturnCode();
        }

        return -1;
    }
}
