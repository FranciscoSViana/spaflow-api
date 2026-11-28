package com.spaflow.customer.adapter.out.notification.email;

import com.spaflow.customer.adapter.out.notification.email.support.ControlledSmtpServer;
import com.spaflow.customer.adapter.out.notification.email.support.ControlledSmtpServer.Behavior;
import com.spaflow.customer.application.port.out.NotificationProviderException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.test.annotation.DirtiesContext;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.util.Properties;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

@DisplayName("SMTP OTP - Resilience Integration Tests")
@Timeout(value = 20, unit = TimeUnit.SECONDS)
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.AFTER_CLASS
)
class SmtpEmailOtpSenderResilienceIntegrationTest {

    private static final String HOST = "127.0.0.1";

    private static final String FROM = "no-reply@spaflow.local";

    private static final String DESTINATION = "cliente@example.com";

    private static final String CODE = "123456";

    // CT01

    @Test
    @DisplayName("Should classify real SMTP connection refused")
    void shouldClassifyRealSmtpConnectionRefused()
            throws Exception {

        int unusedPort = findUnusedLocalPort();

        var sender = createSender(
                unusedPort,
                2000,
                2000,
                2000
        );

        var failure = captureFailure(sender);

        assertFailure(
                failure,
                true,
                "EMAIL_CONNECTION_FAILED"
        );
    }

    // CT02

    @Test
    @DisplayName("Should classify real SMTP read timeout")
    void shouldClassifyRealSmtpReadTimeout()
            throws Exception {

        try (
                var server = new ControlledSmtpServer(
                        Behavior.READ_TIMEOUT
                )
        ) {

            var sender = createSender(
                    server.port(),
                    2000,
                    500,
                    2000
            );

            var failure = captureFailure(sender);

            assertFailure(
                    failure,
                    true,
                    "EMAIL_TIMEOUT"
            );

            assertThat(server.connectionCount())
                    .isEqualTo(1);

            assertThat(server.acceptedMessages())
                    .isZero();

            server.assertHealthy();
        }
    }

    // CT03 - CT07

    @ParameterizedTest(
            name = "{0} -> retryable={1}, errorCode={2}"
    )
    @CsvSource({
            "SERVICE_UNAVAILABLE, true, EMAIL_SMTP_TEMPORARY",
            "MAILBOX_TEMPORARILY_UNAVAILABLE, true, EMAIL_SMTP_TEMPORARY",
            "LOCAL_PROCESSING_ERROR, true, EMAIL_SMTP_TEMPORARY",
            "MAILBOX_REJECTED, false, EMAIL_SMTP_REJECTED",
            "INVALID_MAILBOX, false, EMAIL_SMTP_REJECTED"
    })
    void shouldClassifyRealSmtpResponse(
            Behavior behavior,
            boolean retryable,
            String errorCode
    ) throws Exception {

        try (
                var server = new ControlledSmtpServer(
                        behavior
                )
        ) {

            var sender = createSender(
                    server.port()
            );

            var failure = captureFailure(sender);

            assertFailure(
                    failure,
                    retryable,
                    errorCode
            );

            assertThat(server.connectionCount())
                    .isEqualTo(1);

            assertThat(server.acceptedMessages())
                    .isZero();

            server.assertHealthy();
        }
    }

    // CT08

    @Test
    @DisplayName("Should send email after SMTP provider recovers")
    void shouldSendAfterSmtpProviderRecovers()
            throws Exception {

        try (
                var server = new ControlledSmtpServer(
                        Behavior.MAILBOX_TEMPORARILY_UNAVAILABLE
                )
        ) {

            var sender = createSender(
                    server.port()
            );

            var failure = captureFailure(sender);

            assertFailure(
                    failure,
                    true,
                    "EMAIL_SMTP_TEMPORARY"
            );

            assertThat(server.connectionCount())
                    .isEqualTo(1);

            assertThat(server.acceptedMessages())
                    .isZero();

            // Simula recuperação do provedor.

            server.setBehavior(
                    Behavior.SUCCESS
            );

            // Reutiliza o mesmo adapter.

            sender.send(
                    DESTINATION,
                    CODE
            );

            assertThat(server.connectionCount())
                    .isEqualTo(2);

            assertThat(server.acceptedMessages())
                    .isEqualTo(1);

            server.assertHealthy();
        }
    }

    private SmtpEmailOtpSender createSender(
            int port
    ) {

        return createSender(
                port,
                3000,
                5000,
                5000
        );
    }

    private SmtpEmailOtpSender createSender(
            int port,
            int connectionTimeout,
            int readTimeout,
            int writeTimeout
    ) {

        var mailSender = new JavaMailSenderImpl();

        mailSender.setHost(HOST);

        mailSender.setPort(port);

        mailSender.setProtocol("smtp");

        mailSender.setDefaultEncoding(
                StandardCharsets.UTF_8.name()
        );

        var properties = new Properties();

        properties.setProperty(
                "mail.smtp.auth",
                "false"
        );

        properties.setProperty(
                "mail.smtp.starttls.enable",
                "false"
        );

        properties.setProperty(
                "mail.smtp.connectiontimeout",
                String.valueOf(connectionTimeout)
        );

        properties.setProperty(
                "mail.smtp.timeout",
                String.valueOf(readTimeout)
        );

        properties.setProperty(
                "mail.smtp.writetimeout",
                String.valueOf(writeTimeout)
        );

        properties.setProperty(
                "mail.debug",
                "false"
        );

        mailSender.setJavaMailProperties(
                properties
        );

        return new SmtpEmailOtpSender(
                mailSender,
                new OtpEmailTemplate(),
                new SmtpFailureClassifier(),
                FROM
        );
    }

    private NotificationProviderException captureFailure(
            SmtpEmailOtpSender sender
    ) {

        var failure = catchThrowableOfType(
                NotificationProviderException.class,
                () -> sender.send(
                        DESTINATION,
                        CODE
                )
        );

        assertThat(failure)
                .isNotNull();

        return failure;
    }

    private void assertFailure(
            NotificationProviderException failure,
            boolean retryable,
            String errorCode
    ) {

        assertThat(failure.isRetryable())
                .isEqualTo(retryable);

        assertThat(failure.errorCode())
                .isEqualTo(errorCode);

        assertThat(failure.getMessage())
                .isEqualTo(errorCode);

        assertThat(failure.getCause())
                .isNull();

        assertThat(failure.retryAfter())
                .isEmpty();

        assertThat(failure.toString())
                .doesNotContain(
                        DESTINATION,
                        FROM,
                        CODE
                );
    }

    private int findUnusedLocalPort()
            throws Exception {

        try (
                var socket = new ServerSocket(
                        0,
                        1,
                        InetAddress.getByName(HOST)
                )
        ) {

            return socket.getLocalPort();
        }
    }
}
