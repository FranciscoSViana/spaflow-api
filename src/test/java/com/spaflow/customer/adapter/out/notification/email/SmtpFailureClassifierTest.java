package com.spaflow.customer.adapter.out.notification.email;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.InternetAddress;
import org.eclipse.angus.mail.smtp.SMTPAddressFailedException;
import org.junit.jupiter.api.Test;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailParseException;
import org.springframework.mail.MailPreparationException;
import org.springframework.mail.MailSendException;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class SmtpFailureClassifierTest {

    private final SmtpFailureClassifier classifier =
            new SmtpFailureClassifier();

    @Test
    void shouldClassifyAuthenticationFailureAsPermanent() {

        var result = classifier.classify(
                new MailAuthenticationException(
                        "Authentication failed"
                )
        );

        assertThat(result.isRetryable()).isFalse();

        assertThat(result.errorCode())
                .isEqualTo("EMAIL_AUTH_FAILED");
    }

    @Test
    void shouldClassifyParseFailureAsPermanent() {

        var result = classifier.classify(
                new MailParseException("Invalid message")
        );

        assertThat(result.isRetryable()).isFalse();

        assertThat(result.errorCode())
                .isEqualTo("EMAIL_INVALID_MESSAGE");
    }

    @Test
    void shouldClassifyPreparationFailureAsPermanent() {

        var result = classifier.classify(
                new MailPreparationException("Invalid template")
        );

        assertThat(result.isRetryable()).isFalse();

        assertThat(result.errorCode())
                .isEqualTo("EMAIL_INVALID_MESSAGE");
    }

    @Test
    void shouldClassifyTimeoutAsTransient() {

        var result = classifier.classify(
                new MailSendException(
                        "SMTP failure",
                        new SocketTimeoutException()
                )
        );

        assertThat(result.isRetryable()).isTrue();

        assertThat(result.errorCode())
                .isEqualTo("EMAIL_TIMEOUT");
    }

    @Test
    void shouldClassifyConnectionFailureAsTransient() {

        var result = classifier.classify(
                new MailSendException(
                        "SMTP failure",
                        new ConnectException()
                )
        );

        assertThat(result.isRetryable()).isTrue();

        assertThat(result.errorCode())
                .isEqualTo("EMAIL_CONNECTION_FAILED");
    }

    @Test
    void shouldClassifySmtp450AsTransient() throws Exception {

        var smtpException = new SMTPAddressFailedException(
                new InternetAddress("cliente@example.com"),
                "RCPT TO",
                450,
                "Mailbox temporarily unavailable"
        );

        var result = classifier.classify(
                new MailSendException(
                        "SMTP failure",
                        smtpException
                )
        );

        assertThat(result.isRetryable()).isTrue();

        assertThat(result.errorCode())
                .isEqualTo("EMAIL_SMTP_TEMPORARY");
    }

    @Test
    void shouldClassifySmtp550AsPermanent() throws Exception {

        var smtpException = new SMTPAddressFailedException(
                new InternetAddress("cliente@example.com"),
                "RCPT TO",
                550,
                "Mailbox unavailable"
        );

        var result = classifier.classify(
                new MailSendException(
                        "SMTP failure",
                        smtpException
                )
        );

        assertThat(result.isRetryable()).isFalse();

        assertThat(result.errorCode())
                .isEqualTo("EMAIL_SMTP_REJECTED");
    }

    @Test
    void shouldInspectNextMessagingException() throws Exception {

        var smtpException = new SMTPAddressFailedException(
                new InternetAddress("cliente@example.com"),
                "RCPT TO",
                550,
                "Rejected"
        );

        var messagingException =
                new MessagingException("SMTP error");

        messagingException.setNextException(smtpException);

        var result = classifier.classify(
                new MailSendException(
                        "SMTP failure",
                        messagingException
                )
        );

        assertThat(result.isRetryable()).isFalse();

        assertThat(result.errorCode())
                .isEqualTo("EMAIL_SMTP_REJECTED");
    }

    @Test
    void shouldInspectFailedMessages() throws Exception {

        var smtpException = new SMTPAddressFailedException(
                new InternetAddress("cliente@example.com"),
                "RCPT TO",
                550,
                "Rejected"
        );

        var exception = new MailSendException(
                "SMTP failure",
                null,
                Map.<Object, Exception>of(
                        "message-1",
                        smtpException
                )
        );

        var result = classifier.classify(exception);

        assertThat(result.isRetryable()).isFalse();

        assertThat(result.errorCode())
                .isEqualTo("EMAIL_SMTP_REJECTED");
    }

    @Test
    void shouldClassifyUnknownFailureAsTransient() {

        var result = classifier.classify(
                new MailSendException("Unknown failure")
        );

        assertThat(result.isRetryable()).isTrue();

        assertThat(result.errorCode())
                .isEqualTo("EMAIL_PROVIDER_ERROR");
    }
}
