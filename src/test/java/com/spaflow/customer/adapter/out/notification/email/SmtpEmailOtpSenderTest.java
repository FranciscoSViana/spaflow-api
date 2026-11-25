package com.spaflow.customer.adapter.out.notification.email;

import com.spaflow.customer.application.port.out.NotificationProviderException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.mockito.ArgumentCaptor;

import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

import java.net.SocketTimeoutException;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class SmtpEmailOtpSenderTest {

    private static final String FROM =
            "no-reply@spaflow.local";

    private static final String EMAIL =
            "cliente@example.com";

    private static final String CODE =
            "123456";

    private JavaMailSender mailSender;

    private SmtpEmailOtpSender adapter;

    @BeforeEach
    void setUp() {

        mailSender = mock(JavaMailSender.class);

        adapter = new SmtpEmailOtpSender(
                mailSender,
                new OtpEmailTemplate(),
                new SmtpFailureClassifier(),
                FROM
        );
    }

    @Test
    void shouldSendOtpEmail() {

        adapter.send(EMAIL, CODE);

        var captor = ArgumentCaptor.forClass(
                SimpleMailMessage.class
        );

        verify(mailSender).send(captor.capture());

        SimpleMailMessage message = captor.getValue();

        assertThat(message.getFrom())
                .isEqualTo(FROM);

        assertThat(message.getTo())
                .containsExactly(EMAIL);

        assertThat(message.getSubject())
                .isEqualTo("SpaFlow - Código de verificação");

        assertThat(message.getText())
                .contains(CODE);
    }

    @Test
    void shouldPreserveOtpLeadingZeros() {

        adapter.send(EMAIL, "000123");

        var captor = ArgumentCaptor.forClass(
                SimpleMailMessage.class
        );

        verify(mailSender).send(captor.capture());

        assertThat(captor.getValue().getText())
                .contains("000123");
    }

    @Test
    void shouldRejectInvalidDestination() {

        assertThatThrownBy(
                () -> adapter.send("invalid-email", CODE)
        )
                .isInstanceOfSatisfying(
                        NotificationProviderException.class,
                        exception -> {

                            assertThat(exception.isRetryable())
                                    .isFalse();

                            assertThat(exception.errorCode())
                                    .isEqualTo(
                                            "EMAIL_INVALID_DESTINATION"
                                    );
                        }
                );

        verifyNoInteractions(mailSender);
    }

    @Test
    void shouldRejectHeaderInjection() {

        assertThatThrownBy(
                () -> adapter.send(
                        EMAIL + "\r\nBcc: other@example.com",
                        CODE
                )
        )
                .isInstanceOf(NotificationProviderException.class)
                .hasMessage("EMAIL_INVALID_DESTINATION");

        verifyNoInteractions(mailSender);
    }

    @Test
    void shouldRejectMultipleRecipients() {

        assertThatThrownBy(
                () -> adapter.send(
                        "cliente@example.com,other@example.com",
                        CODE
                )
        )
                .isInstanceOf(NotificationProviderException.class)
                .hasMessage("EMAIL_INVALID_DESTINATION");

        verifyNoInteractions(mailSender);
    }

    @Test
    void shouldRejectInvalidOtp() {

        assertThatThrownBy(
                () -> adapter.send(EMAIL, "12345")
        )
                .isInstanceOf(NotificationProviderException.class)
                .hasMessage("EMAIL_INVALID_OTP");

        verifyNoInteractions(mailSender);
    }

    @Test
    void shouldRejectInvalidSenderConfiguration() {

        assertThatThrownBy(
                () -> new SmtpEmailOtpSender(
                        mailSender,
                        new OtpEmailTemplate(),
                        new SmtpFailureClassifier(),
                        "invalid-sender"
                )
        ).isInstanceOf(IllegalArgumentException.class);

        verifyNoInteractions(mailSender);
    }

    @Test
    void shouldConvertAuthenticationFailure() {

        doThrow(
                new MailAuthenticationException(
                        "Invalid SMTP credentials"
                )
        )
                .when(mailSender)
                .send(any(SimpleMailMessage.class));

        assertThatThrownBy(
                () -> adapter.send(EMAIL, CODE)
        )
                .isInstanceOfSatisfying(
                        NotificationProviderException.class,
                        exception -> {

                            assertThat(exception.isRetryable())
                                    .isFalse();

                            assertThat(exception.errorCode())
                                    .isEqualTo("EMAIL_AUTH_FAILED");
                        }
                );
    }

    @Test
    void shouldConvertTimeoutToTransientFailure() {

        doThrow(
                new MailSendException(
                        "SMTP timeout",
                        new SocketTimeoutException()
                )
        )
                .when(mailSender)
                .send(any(SimpleMailMessage.class));

        assertThatThrownBy(
                () -> adapter.send(EMAIL, CODE)
        )
                .isInstanceOfSatisfying(
                        NotificationProviderException.class,
                        exception -> {

                            assertThat(exception.isRetryable())
                                    .isTrue();

                            assertThat(exception.errorCode())
                                    .isEqualTo("EMAIL_TIMEOUT");
                        }
                );
    }

    @Test
    void shouldNotExposeSensitiveProviderInformation() {

        doThrow(
                new MailSendException(
                        "Failed sending " + CODE + " to " + EMAIL
                )
        )
                .when(mailSender)
                .send(any(SimpleMailMessage.class));

        assertThatThrownBy(
                () -> adapter.send(EMAIL, CODE)
        )
                .isInstanceOfSatisfying(
                        NotificationProviderException.class,
                        exception -> {

                            assertThat(exception.getMessage())
                                    .isEqualTo("EMAIL_PROVIDER_ERROR")
                                    .doesNotContain(CODE)
                                    .doesNotContain(EMAIL);

                            assertThat(exception.getCause())
                                    .isNull();
                        }
                );
    }
}
