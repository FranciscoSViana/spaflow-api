package com.spaflow.customer.integration.otp.support;

import com.spaflow.customer.application.usecase.OtpCryptoService;
import com.spaflow.customer.application.usecase.OtpNotificationWorker;
import com.spaflow.customer.application.usecase.PublicCustomerVerificationService;
import com.spaflow.customer.domain.model.VerificationChannel;
import com.spaflow.shared.support.RateLimitTestSupport;
import com.spaflow.shared.support.TestJwtKeys;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.utility.DockerImageName;

import java.net.http.HttpClient;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;

public abstract class OtpIntegrationTestSupport {

    protected static final String SLUG = "spa-otp-e2e";

    protected static final String EMAIL = "cliente@example.com";

    protected static final String PHONE = "+15550100100";

    private static final String PREFIX = "spaflow.public-booking.verification.";

    private static final String HMAC_KEY = testKey();

    private static final String OUTBOX_KEY = testKey();

    @Container
    protected static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>(
                    "postgres:17-alpine"
            );

    @Container
    protected static final GenericContainer<?> MAILPIT =
            new GenericContainer<>(
                    DockerImageName.parse(
                            "axllent/mailpit:v1.21.8"
                    )
            )
                    .withExposedPorts(1025, 8025)
                    .withEnv("MP_MAX_MESSAGES", "100")
                    .waitingFor(
                            Wait.forHttp("/api/v1/messages")
                                    .forPort(8025)
                                    .forStatusCode(200)
                    )
                    .withStartupTimeout(
                            Duration.ofSeconds(60)
                    );

    @Container
    protected static final GenericContainer<?> WIREMOCK =
            new GenericContainer<>(
                    DockerImageName.parse(
                            "wiremock/wiremock:3.12.1"
                    )
            )
                    .withExposedPorts(8080)
                    .waitingFor(
                            Wait.forHttp("/__admin/mappings")
                                    .forPort(8080)
                                    .forStatusCode(200)
                    )
                    .withStartupTimeout(
                            Duration.ofSeconds(60)
                    );

    @Autowired
    protected JdbcTemplate jdbc;

    @Autowired
    protected PublicCustomerVerificationService service;

    @Autowired
    protected OtpNotificationWorker worker;

    @Autowired
    protected OtpCryptoService crypto;

    @Autowired
    protected ApplicationContext context;

    protected UUID tenantId;

    protected MailpitTestClient mailpit;

    protected WireMockSmsTestClient sms;

    private HttpClient adminClient;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {

        TestJwtKeys.register(registry);

        registry.add(
                "spring.datasource.url",
                POSTGRES::getJdbcUrl
        );

        registry.add(
                "spring.datasource.username",
                POSTGRES::getUsername
        );

        registry.add(
                "spring.datasource.password",
                POSTGRES::getPassword
        );

        registry.add(
                PREFIX + "hmac-secret-base64",
                () -> HMAC_KEY
        );

        registry.add(
                PREFIX + "outbox-key-base64",
                () -> OUTBOX_KEY
        );

        registry.add(
                PREFIX + "outbox-key-version",
                () -> "v1"
        );

        registry.add(
                PREFIX + "outbox.enabled",
                () -> true
        );

        registry.add(
                PREFIX + "outbox.lease-duration",
                () -> "PT30S"
        );

        registry.add(
                PREFIX + "outbox.initial-backoff",
                () -> "PT5S"
        );

        registry.add(
                PREFIX + "outbox.max-backoff",
                () -> "PT60S"
        );

        registry.add(
                PREFIX + "otp-ttl",
                () -> "PT5M"
        );

        registry.add(
                PREFIX + "token-ttl",
                () -> "PT10M"
        );

        registry.add(
                PREFIX + "resend-cooldown",
                () -> "PT60S"
        );

        registry.add(
                "spaflow.booking.expiration.enabled",
                () -> false
        );

        registry.add(
                "spring.mail.host",
                MAILPIT::getHost
        );

        registry.add(
                "spring.mail.port",
                () -> MAILPIT.getMappedPort(1025)
        );

        registry.add(
                "spring.mail.default-encoding",
                () -> "UTF-8"
        );

        registry.add(
                "spring.mail.properties.mail.smtp.auth",
                () -> "false"
        );

        registry.add(
                "spring.mail.properties.mail.smtp.starttls.enable",
                () -> "false"
        );

        registry.add(
                "spring.mail.properties.mail.smtp.starttls.required",
                () -> "false"
        );

        registry.add(
                "spring.mail.properties.mail.smtp.connectiontimeout",
                () -> "3000"
        );

        registry.add(
                "spring.mail.properties.mail.smtp.timeout",
                () -> "5000"
        );

        registry.add(
                "spring.mail.properties.mail.smtp.writetimeout",
                () -> "5000"
        );

        registry.add(
                "spring.mail.properties.mail.debug",
                () -> "false"
        );

        registry.add(
                PREFIX + "notification.email.from",
                () -> "no-reply@spaflow.local"
        );

        registry.add(
                PREFIX + "notification.sms.base-url",
                OtpIntegrationTestSupport::smsBaseUrl
        );

        registry.add(
                PREFIX + "notification.sms.messages-path",
                () -> "/v1/messages"
        );

        registry.add(
                PREFIX + "notification.sms.api-token",
                () -> "spaflow-e2e-test-token"
        );

        registry.add(
                PREFIX + "notification.sms.connect-timeout",
                () -> "PT3S"
        );

        registry.add(
                PREFIX + "notification.sms.read-timeout",
                () -> "PT5S"
        );

        RateLimitTestSupport.registerOtpTestProperties(registry);
    }

    private static String testKey() {

        byte[] bytes = new byte[32];

        new SecureRandom().nextBytes(bytes);

        return Base64.getEncoder()
                .encodeToString(bytes);
    }

    private static String smsBaseUrl() {

        return "http://"
                + WIREMOCK.getHost()
                + ":"
                + WIREMOCK.getMappedPort(8080);
    }

    private static String mailpitBaseUrl() {

        return "http://"
                + MAILPIT.getHost()
                + ":"
                + MAILPIT.getMappedPort(8025);
    }

    @BeforeEach
    void prepareInfrastructure() throws Exception {

        jdbc.update("DELETE FROM otp_notification_outbox");

        jdbc.update("DELETE FROM public_customer_verifications");

        jdbc.update("""
                DELETE FROM tenant_settings
                WHERE tenant_id IN (
                    SELECT id
                    FROM tenants
                    WHERE slug = ?
                )
                """, SLUG);

        jdbc.update("DELETE FROM tenants WHERE slug = ?", SLUG);

        jdbc.execute("DELETE FROM rate_limit_counters");

        tenantId = createTenant(SLUG);

        adminClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(3))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();

        mailpit = new MailpitTestClient(
                adminClient,
                mailpitBaseUrl()
        );

        sms = new WireMockSmsTestClient(
                adminClient,
                smsBaseUrl()
        );

        mailpit.clear();

        sms.reset();
        sms.stubAccepted();
    }

    @AfterEach
    void closeInfrastructureClients() {

        if (adminClient != null) {

            adminClient.close();
        }
    }

    protected UUID createTenant(String slug) {

        UUID id = UUID.randomUUID();

        jdbc.update("""
                        INSERT INTO tenants (
                            id,
                            name,
                            slug,
                            status,
                            timezone
                        )
                        VALUES (?, ?, ?, 'ACTIVE', 'America/Sao_Paulo')
                        """,
                id,
                "Spa OTP Integration Test",
                slug
        );

        jdbc.update("""
                        INSERT INTO tenant_settings (
                            tenant_id,
                            public_name,
                            public_booking_enabled
                        )
                        VALUES (?, ?, TRUE)
                        """,
                id,
                "Spa OTP Integration Test"
        );

        return id;
    }

    protected PublicCustomerVerificationService.StartResult start(
            VerificationChannel channel
    ) {

        return service.start(
                SLUG,
                new PublicCustomerVerificationService.StartCommand(
                        "Cliente Teste",
                        EMAIL,
                        PHONE,
                        channel
                )
        );
    }

    protected Map<String, Object> verification(
            UUID verificationId
    ) {

        return jdbc.queryForMap("""
                        SELECT *
                        FROM public_customer_verifications
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                tenantId,
                verificationId
        );
    }

    protected Map<String, Object> notification(
            UUID verificationId
    ) {

        return jdbc.queryForMap("""
                        SELECT *
                        FROM otp_notification_outbox
                        WHERE tenant_id = ?
                          AND verification_id = ?
                        ORDER BY created_at DESC, id DESC
                        LIMIT 1
                        """,
                tenantId,
                verificationId
        );
    }
}
