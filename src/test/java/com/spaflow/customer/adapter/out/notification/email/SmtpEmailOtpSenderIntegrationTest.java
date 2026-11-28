package com.spaflow.customer.adapter.out.notification.email;

import com.spaflow.customer.application.port.out.NotificationProviderException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.test.annotation.DirtiesContext;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Properties;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.awaitility.Awaitility.await;

@Testcontainers
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.AFTER_CLASS
)
class SmtpEmailOtpSenderIntegrationTest {

    private static final int SMTP_PORT = 1025;

    private static final int HTTP_PORT = 8025;

    private static final String FROM = "no-reply@spaflow.local";

    private static final String CODE = "123456";

    private final JsonMapper jsonMapper = new JsonMapper();

    @Container
    static final GenericContainer<?> MAILPIT =
            new GenericContainer<>(
                    DockerImageName.parse(
                            "axllent/mailpit:v1.21.8"
                    )
            )
                    .withExposedPorts(
                            SMTP_PORT,
                            HTTP_PORT
                    )
                    .withEnv(
                            "MP_MAX_MESSAGES",
                            "100"
                    )
                    .waitingFor(
                            Wait.forHttp("/api/v1/messages")
                                    .forPort(HTTP_PORT)
                                    .forStatusCode(200)
                    )
                    .withStartupTimeout(
                            Duration.ofSeconds(60)
                    );

    private final HttpClient httpClient =
            HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(3))
                    .followRedirects(
                            HttpClient.Redirect.NEVER
                    )
                    .build();

    private JavaMailSenderImpl mailSender;

    private SmtpEmailOtpSender sender;

    @BeforeEach
    void setUp() throws Exception {

        mailSender = createMailSender();

        sender = new SmtpEmailOtpSender(
                mailSender,
                new OtpEmailTemplate(),
                new SmtpFailureClassifier(),
                FROM
        );

        mailSender.testConnection();

        clearMessages();
    }

    private JavaMailSenderImpl createMailSender() {

        JavaMailSenderImpl javaMailSender =
                new JavaMailSenderImpl();

        javaMailSender.setHost(
                MAILPIT.getHost()
        );

        javaMailSender.setPort(
                MAILPIT.getMappedPort(SMTP_PORT)
        );

        javaMailSender.setProtocol("smtp");

        javaMailSender.setDefaultEncoding(
                StandardCharsets.UTF_8.name()
        );

        Properties properties =
                javaMailSender.getJavaMailProperties();

        properties.put(
                "mail.smtp.auth",
                "false"
        );

        properties.put(
                "mail.smtp.starttls.enable",
                "false"
        );

        properties.put(
                "mail.smtp.connectiontimeout",
                "3000"
        );

        properties.put(
                "mail.smtp.timeout",
                "5000"
        );

        properties.put(
                "mail.smtp.writetimeout",
                "5000"
        );

        properties.put(
                "mail.debug",
                "false"
        );

        return javaMailSender;
    }

    private URI apiUri(String path) {

        return URI.create(
                "http://"
                        + MAILPIT.getHost()
                        + ":"
                        + MAILPIT.getMappedPort(HTTP_PORT)
                        + path
        );
    }

    private JsonNode getMessage(String messageId)
            throws Exception {

        HttpRequest request =
                HttpRequest.newBuilder()
                        .uri(
                                apiUri(
                                        "/api/v1/message/"
                                                + messageId
                                )
                        )
                        .timeout(Duration.ofSeconds(5))
                        .GET()
                        .build();

        HttpResponse<String> response =
                httpClient.send(
                        request,
                        HttpResponse.BodyHandlers.ofString(
                                StandardCharsets.UTF_8
                        )
                );

        assertThat(response.statusCode())
                .isEqualTo(200);

        return jsonMapper.readTree(
                response.body()
        );
    }

    private String getMessages() throws Exception {

        HttpRequest request =
                HttpRequest.newBuilder()
                        .uri(
                                apiUri("/api/v1/messages")
                        )
                        .timeout(
                                Duration.ofSeconds(5)
                        )
                        .GET()
                        .build();

        HttpResponse<String> response =
                httpClient.send(
                        request,
                        HttpResponse.BodyHandlers.ofString(
                                StandardCharsets.UTF_8
                        )
                );

        assertThat(response.statusCode())
                .isEqualTo(200);

        return response.body();
    }

    private void clearMessages() throws Exception {

        HttpRequest request =
                HttpRequest.newBuilder()
                        .uri(
                                apiUri("/api/v1/messages")
                        )
                        .timeout(
                                Duration.ofSeconds(5)
                        )
                        .DELETE()
                        .build();

        HttpResponse<Void> response =
                httpClient.send(
                        request,
                        HttpResponse.BodyHandlers.discarding()
                );

        assertThat(response.statusCode())
                .isIn(200, 204);
    }

    private String uniqueEmail() {

        return "cliente-"
                + UUID.randomUUID()
                + "@example.com";
    }

    private void assertNoMessages()
            throws Exception {

        JsonNode response =
                jsonMapper.readTree(
                        getMessages()
                );

        assertThat(
                response.path("total").asInt(-1)
        ).isZero();
    }

    private void awaitMessage(String destination, String code) {

        await()
                .atMost(Duration.ofSeconds(10))
                .pollInterval(Duration.ofMillis(250))
                .untilAsserted(() -> {

                    JsonNode response =
                            jsonMapper.readTree(
                                    getMessages()
                            );

                    JsonNode messages =
                            response.path("messages");

                    assertThat(messages.isArray())
                            .isTrue();

                    assertThat(messages.size())
                            .isEqualTo(1);

                    String messageId =
                            messages.get(0)
                                    .path("ID")
                                    .stringValue();

                    assertThat(messageId)
                            .isNotBlank();

                    JsonNode message =
                            getMessage(messageId);

                    assertThat(
                            message.path("Subject")
                                    .stringValue()
                    ).isEqualTo(
                            new OtpEmailTemplate()
                                    .subject()
                    );

                    assertThat(
                            message.path("From")
                                    .path("Address")
                                    .stringValue()
                    ).isEqualTo(FROM);

                    JsonNode recipients =
                            message.path("To");

                    assertThat(recipients.isArray())
                            .isTrue();

                    assertThat(recipients.size())
                            .isEqualTo(1);

                    assertThat(
                            recipients.get(0)
                                    .path("Address")
                                    .stringValue()
                    ).isEqualTo(destination);

                    assertThat(
                            message.path("Text")
                                    .stringValue()
                    )
                            .contains(code)
                            .contains("Não compartilhe")
                            .contains("SpaFlow");
                });
    }

    // CT01

    @Test
    void shouldSendOtpThroughRealSmtpConnection() {

        String destination = uniqueEmail();

        sender.send(
                destination,
                CODE
        );

        awaitMessage(
                destination,
                CODE
        );
    }

    // CT02

    @Test
    void shouldPreserveLeadingZerosInOtp() {

        String destination = uniqueEmail();

        sender.send(
                destination,
                "000123"
        );

        awaitMessage(
                destination,
                "000123"
        );
    }

    // CT03

    @Test
    void shouldRejectInvalidDestinationWithoutSending()
            throws Exception {

        var failure = catchThrowableOfType(
                NotificationProviderException.class,
                () -> sender.send(
                        "invalid-email",
                        CODE
                )
        );

        assertThat(failure)
                .isNotNull();

        assertThat(failure.isRetryable())
                .isFalse();

        assertThat(failure.errorCode())
                .isEqualTo(
                        "EMAIL_INVALID_DESTINATION"
                );

        assertNoMessages();
    }

    // CT04

    @Test
    void shouldRejectInvalidOtpWithoutSending()
            throws Exception {

        String destination = uniqueEmail();

        var failure = catchThrowableOfType(
                NotificationProviderException.class,
                () -> sender.send(
                        destination,
                        "12345"
                )
        );

        assertThat(failure)
                .isNotNull();

        assertThat(failure.isRetryable())
                .isFalse();

        assertThat(failure.errorCode())
                .isEqualTo(
                        "EMAIL_INVALID_OTP"
                );

        assertNoMessages();
    }

    // CT05

    @Test
    void shouldRejectHeaderInjectionWithoutSending()
            throws Exception {

        String destination =
                "cliente@example.com\r\n"
                        + "Bcc: atacante@example.com";

        var failure = catchThrowableOfType(
                NotificationProviderException.class,
                () -> sender.send(
                        destination,
                        CODE
                )
        );

        assertThat(failure)
                .isNotNull();

        assertThat(failure.isRetryable())
                .isFalse();

        assertThat(failure.errorCode())
                .isEqualTo(
                        "EMAIL_INVALID_DESTINATION"
                );

        assertNoMessages();
    }
}
