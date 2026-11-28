package com.spaflow.booking.support;

import com.spaflow.customer.application.port.out.CustomerVerificationRepositoryPort;
import com.spaflow.customer.application.usecase.OtpCryptoService;
import com.spaflow.customer.domain.model.VerificationChannel;
import com.spaflow.shared.support.TestJwtKeys;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.sql.Time;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Base64;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spaflow.public-booking.verification.outbox.enabled=false",
        "spaflow.booking.expiration.enabled=false",
        "spaflow.security.rate-limit.cleanup.enabled=false",
        "spaflow.security.rate-limit.policies[PUBLIC_BOOKING_CREATE_IP].limit=100",
        "spaflow.security.rate-limit.policies[PUBLIC_BOOKING_CREATE_IP].window=PT10M"
})
@AutoConfigureMockMvc
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
public abstract class PublicBookingIntegrationTestSupport {

    @Container
    protected static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

    protected static final ZoneId ZONE = ZoneId.of("America/Sao_Paulo");

    private static final SecureRandom RANDOM = new SecureRandom();

    private static final String OTP_KEY = generateKey();
    private static final String OUTBOX_KEY = generateKey();
    private static final String RATE_LIMIT_KEY = generateKey();

    @Autowired
    protected MockMvc mvc;

    @Autowired
    protected JdbcTemplate jdbc;

    @Autowired
    protected OtpCryptoService otpCrypto;

    @Autowired
    protected CustomerVerificationRepositoryPort verifications;

    @Autowired
    protected PlatformTransactionManager transactionManager;

    protected TransactionTemplate transactions;

    protected final ObjectMapper mapper = new ObjectMapper();

    public record Fixture(
            UUID tenantId,
            String slug,
            UUID serviceId,
            UUID professionalId,
            Instant start
    ) {
    }

    public record VerifiedToken(
            UUID verificationId,
            String token
    ) {
        @Override
        public String toString() {
            return "VerifiedToken[token=[REDACTED]]";
        }
    }

    public record PublicBookingFixture(
            UUID tenantId,
            String slug,
            UUID bookingId,
            UUID verificationId
    ) {
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {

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
                "spaflow.public-booking.verification.hmac-secret-base64",
                () -> OTP_KEY
        );

        registry.add(
                "spaflow.public-booking.verification.outbox-key-base64",
                () -> OUTBOX_KEY
        );

        registry.add(
                "spaflow.security.rate-limit.hmac-secret-base64",
                () -> RATE_LIMIT_KEY
        );

        TestJwtKeys.register(registry);
    }

    private static String generateKey() {

        byte[] bytes = new byte[32];

        RANDOM.nextBytes(bytes);

        return Base64.getEncoder().encodeToString(bytes);
    }

    @BeforeEach
    void initializeIntegrationSupport() {

        transactions = new TransactionTemplate(
                transactionManager
        );

        // Executado exclusivamente no banco descartável.
        jdbc.update("DELETE FROM rate_limit_counters");
    }

    protected Fixture createFixture() {

        UUID tenantId = UUID.randomUUID();
        UUID categoryId = UUID.randomUUID();
        UUID serviceId = UUID.randomUUID();
        UUID professionalId = UUID.randomUUID();

        String slug = "public-booking-" + tenantId;

        LocalDate date = LocalDate.now(ZONE)
                .plusDays(7);

        Instant start = date.atTime(14, 0)
                .atZone(ZONE)
                .toInstant();

        Timestamp now = Timestamp.from(Instant.now());

        jdbc.update("""
                        INSERT INTO tenants (
                            id, name, slug, status, timezone
                        )
                        VALUES (?, ?, ?, 'ACTIVE', ?)
                        """,
                tenantId,
                "SpaFlow Integration Test",
                slug,
                ZONE.getId()
        );

        jdbc.update("""
                        INSERT INTO tenant_settings (
                            tenant_id,
                            public_name,
                            public_booking_enabled
                        )
                        VALUES (?, ?, TRUE)
                        """,
                tenantId,
                "SpaFlow Integration Test"
        );

        jdbc.update("""
                        INSERT INTO service_categories (
                            id, tenant_id, name,
                            active, created_at, updated_at
                        )
                        VALUES (?, ?, ?, TRUE, ?, ?)
                        """,
                categoryId,
                tenantId,
                "Massagens",
                now,
                now
        );

        jdbc.update("""
                        INSERT INTO spa_services (
                            id, tenant_id, category_id,
                            name, duration_minutes, price,
                            status, public_visible,
                            created_at, updated_at
                        )
                        VALUES (?, ?, ?, ?, ?, ?, 'ACTIVE', TRUE, ?, ?)
                        """,
                serviceId,
                tenantId,
                categoryId,
                "Massagem Relaxante",
                60,
                new BigDecimal("150.00"),
                now,
                now
        );

        jdbc.update("""
                        INSERT INTO professionals (
                            id, tenant_id, full_name,
                            status, public_visible,
                            created_at, updated_at
                        )
                        VALUES (?, ?, ?, 'ACTIVE', TRUE, ?, ?)
                        """,
                professionalId,
                tenantId,
                "Profissional Teste",
                now,
                now
        );

        jdbc.update("""
                        INSERT INTO professional_services (
                            tenant_id,
                            professional_id,
                            service_id,
                            created_at
                        )
                        VALUES (?, ?, ?, ?)
                        """,
                tenantId,
                professionalId,
                serviceId,
                now
        );

        for (UUID owner : new UUID[]{null, professionalId}) {

            jdbc.update("""
                            INSERT INTO availability_weekly_hours (
                                id, tenant_id, professional_id,
                                day_of_week, start_time, end_time
                            )
                            VALUES (?, ?, ?, ?, ?, ?)
                            """,
                    UUID.randomUUID(),
                    tenantId,
                    owner,
                    date.getDayOfWeek().getValue(),
                    Time.valueOf("08:00:00"),
                    Time.valueOf("20:00:00")
            );
        }

        return new Fixture(
                tenantId,
                slug,
                serviceId,
                professionalId,
                start
        );
    }

    protected VerifiedToken createVerifiedToken(
            Fixture fixture
    ) {

        UUID verificationId = UUID.randomUUID();

        String rawToken = otpCrypto.generateToken();

        String email = verificationId + "@example.test";

        String phone = "+55119" + String.format(
                "%08d",
                RANDOM.nextInt(100_000_000)
        );

        String codeHash = otpCrypto.hashCode(
                fixture.tenantId(),
                verificationId,
                VerificationChannel.EMAIL.name(),
                "123456"
        );

        Instant now = Instant.now();

        verifications.create(
                verificationId,
                fixture.tenantId(),
                "Cliente Teste",
                email,
                phone,
                VerificationChannel.EMAIL,
                codeHash,
                now.plusSeconds(300)
        );

        boolean verified = verifications.markVerified(
                fixture.tenantId(),
                verificationId,
                VerificationChannel.EMAIL,
                now,
                otpCrypto.hashToken(rawToken),
                now.plusSeconds(600)
        );

        assertThat(verified).isTrue();

        return new VerifiedToken(
                verificationId,
                rawToken
        );
    }

    protected PublicBookingFixture createPublicBooking()
            throws Exception {

        return createPublicBooking(createFixture());
    }

    protected PublicBookingFixture createPublicBooking(Fixture fixture) throws Exception {

        VerifiedToken verification =
                createVerifiedToken(fixture);

        String response = mvc.perform(
                        post("/api/v1/public/"
                                + fixture.slug()
                                + "/bookings")
                                .header(
                                        "Idempotency-Key",
                                        UUID.randomUUID().toString()
                                )
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content("""
                                        {
                                            "verificationToken": "%s",
                                            "serviceId": "%s",
                                            "professionalId": "%s",
                                            "start": "%s",
                                            "customerMessage": "Teste de integração"
                                        }
                                        """.formatted(
                                        verification.token(),
                                        fixture.serviceId(),
                                        fixture.professionalId(),
                                        fixture.start()
                                ))
                )
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.bookingId").isNotEmpty())
                .andReturn()
                .getResponse()
                .getContentAsString();

        UUID bookingId = UUID.fromString(
                mapper.readTree(response)
                        .get("bookingId")
                        .stringValue()
        );

        return new PublicBookingFixture(
                fixture.tenantId(),
                fixture.slug(),
                bookingId,
                verification.verificationId()
        );
    }
}
