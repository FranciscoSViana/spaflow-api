package com.spaflow.booking.adapter.in.web;

import com.spaflow.customer.application.port.out.CustomerVerificationRepositoryPort;
import com.spaflow.customer.application.usecase.OtpCryptoService;
import com.spaflow.customer.domain.model.VerificationChannel;
import com.spaflow.shared.support.TestJwtKeys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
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
import java.time.ZonedDateTime;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "spaflow.public-booking.verification.outbox.enabled=false",
        "spaflow.booking.expiration.enabled=false",
        "spaflow.security.rate-limit.cleanup.enabled=false",
        "spaflow.security.rate-limit.policies[PUBLIC_BOOKING_CREATE_IP].limit=5",
        "spaflow.security.rate-limit.policies[PUBLIC_BOOKING_CREATE_IP].window=PT10M"
})
@AutoConfigureMockMvc
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class PublicBookingHttpIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:17-alpine");

    private static final ZoneId ZONE = ZoneId.of("America/Sao_Paulo");

    private static final String OTP_KEY = generateKey();

    private static final String OUTBOX_KEY = generateKey();

    private static final String RATE_LIMIT_KEY = generateKey();

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private OtpCryptoService crypto;

    @Autowired
    private CustomerVerificationRepositoryPort verifications;

    private final ObjectMapper mapper = new ObjectMapper();

    private Fixture primary;

    record Fixture(
            UUID tenantId,
            String slug,
            UUID serviceId,
            UUID professionalId,
            Instant start
    ) {
    }

    record VerifiedToken(
            UUID verificationId,
            String token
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

        new SecureRandom().nextBytes(bytes);

        return Base64.getEncoder()
                .encodeToString(bytes);
    }

    @BeforeEach
    void setUp() throws Exception {

        // Exclusivamente no PostgreSQL descartável do Testcontainers.
        jdbc.update("DELETE FROM rate_limit_counters");

        primary = fixture();

        // Validar publicação do serviço.
        mvc.perform(
                        get("/api/v1/public/"
                                + primary.slug()
                                + "/services")
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id")
                        .value(primary.serviceId().toString()));

        // Validar publicação e vínculo do profissional.
        mvc.perform(
                        get("/api/v1/public/"
                                + primary.slug()
                                + "/professionals")
                                .param(
                                        "serviceId",
                                        primary.serviceId().toString()
                                )
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id")
                        .value(primary.professionalId().toString()));
    }

    private Fixture fixture() {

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

        // 1. Criar tenant ativo.
        jdbc.update("""
                        INSERT INTO tenants (
                            id,
                            name,
                            slug,
                            status,
                            timezone
                        )
                        VALUES (?, ?, ?, 'ACTIVE', ?)
                        """,
                tenantId,
                "SpaFlow Public Booking Test",
                slug,
                ZONE.getId()
        );

        // 2. Habilitar agendamento público.
        jdbc.update("""
                        INSERT INTO tenant_settings (
                            tenant_id,
                            public_name,
                            public_booking_enabled
                        )
                        VALUES (?, ?, TRUE)
                        """,
                tenantId,
                "SpaFlow Public Booking Test"
        );

        // 3. Criar categoria.
        jdbc.update("""
                        INSERT INTO service_categories (
                            id,
                            tenant_id,
                            name,
                            active,
                            created_at,
                            updated_at
                        )
                        VALUES (?, ?, ?, TRUE, ?, ?)
                        """,
                categoryId,
                tenantId,
                "Massagens",
                now,
                now
        );

        // 4. Criar serviço ativo e publicado.
        jdbc.update("""
                        INSERT INTO spa_services (
                            id,
                            tenant_id,
                            category_id,
                            name,
                            duration_minutes,
                            price,
                            status,
                            public_visible,
                            created_at,
                            updated_at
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

        // 5. Criar profissional ativo e publicado.
        jdbc.update("""
                        INSERT INTO professionals (
                            id,
                            tenant_id,
                            full_name,
                            status,
                            public_visible,
                            created_at,
                            updated_at
                        )
                        VALUES (?, ?, ?, 'ACTIVE', TRUE, ?, ?)
                        """,
                professionalId,
                tenantId,
                "Profissional Teste",
                now,
                now
        );

        // 6. Vincular profissional ao serviço.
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

        // 7. Configurar disponibilidade do spa
        // e do profissional.
        for (UUID owner : new UUID[]{null, professionalId}) {

            jdbc.update("""
                            INSERT INTO availability_weekly_hours (
                                id,
                                tenant_id,
                                professional_id,
                                day_of_week,
                                start_time,
                                end_time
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

    private VerifiedToken verifiedToken(Fixture fixture) {

        String email = UUID.randomUUID()
                + "@example.test";

        String phone = "+55119" + String.format(
                "%08d",
                new SecureRandom()
                        .nextInt(100_000_000)
        );

        return verifiedToken(
                fixture,
                "Cliente Teste",
                email,
                phone
        );
    }

    private VerifiedToken verifiedToken(
            Fixture fixture,
            String fullName,
            String email,
            String phone
    ) {

        UUID verificationId = UUID.randomUUID();

        String token = crypto.generateToken();

        String codeHash = crypto.hashCode(
                fixture.tenantId(),
                verificationId,
                VerificationChannel.EMAIL.name(),
                "123456"
        );

        Instant now = Instant.now();

        verifications.create(
                verificationId,
                fixture.tenantId(),
                fullName,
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
                crypto.hashToken(token),
                now.plusSeconds(600)
        );

        assertThat(verified).isTrue();

        return new VerifiedToken(
                verificationId,
                token
        );
    }

    private MockHttpServletRequestBuilder request(
            Fixture fixture,
            VerifiedToken verification,
            UUID key,
            String message
    ) {

        return post(
                "/api/v1/public/"
                        + fixture.slug()
                        + "/bookings"
        )
                .header("Idempotency-Key", key.toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {
                            "verificationToken": "%s",
                            "serviceId": "%s",
                            "professionalId": "%s",
                            "start": "%s",
                            "customerMessage": "%s"
                        }
                        """.formatted(
                        verification.token(),
                        fixture.serviceId(),
                        fixture.professionalId(),
                        fixture.start(),
                        message
                ));
    }

    private int count(
            String table,
            Fixture fixture
    ) {

        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM "
                        + table
                        + " WHERE tenant_id = ?",
                Integer.class,
                fixture.tenantId()
        );
    }

    private boolean consumed(
            Fixture fixture,
            VerifiedToken verification
    ) {

        return Boolean.TRUE.equals(
                jdbc.queryForObject("""
                                SELECT consumed_at IS NOT NULL
                                FROM public_customer_verifications
                                WHERE tenant_id = ?
                                  AND id = ?
                                """,
                        Boolean.class,
                        fixture.tenantId(),
                        verification.verificationId()
                )
        );
    }

    private void assertCounts(
            Fixture fixture,
            int customers,
            int bookings,
            int idempotency
    ) {

        assertThat(count("customers", fixture))
                .isEqualTo(customers);

        assertThat(count("appointments", fixture))
                .isEqualTo(bookings);

        assertThat(count("appointment_status_history", fixture))
                .isEqualTo(bookings);

        assertThat(count("public_booking_idempotency", fixture))
                .isEqualTo(idempotency);

        assertThat(count("booking_idempotency", fixture))
                .isEqualTo(bookings);
    }

    private List<MvcResult> executeConcurrently(
            Callable<MvcResult> firstRequest,
            Callable<MvcResult> secondRequest
    ) throws Exception {

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        CountDownLatch ready = new CountDownLatch(2);

        CountDownLatch start = new CountDownLatch(1);

        try {

            Future<MvcResult> first = executor.submit(() -> {

                ready.countDown();

                if (!start.await(10, TimeUnit.SECONDS)) {
                    throw new IllegalStateException(
                            "Timeout aguardando início concorrente."
                    );
                }

                return firstRequest.call();
            });

            Future<MvcResult> second = executor.submit(() -> {

                ready.countDown();

                if (!start.await(10, TimeUnit.SECONDS)) {
                    throw new IllegalStateException(
                            "Timeout aguardando início concorrente."
                    );
                }

                return secondRequest.call();
            });

            assertThat(
                    ready.await(10, TimeUnit.SECONDS)
            ).isTrue();

            start.countDown();

            return List.of(
                    first.get(30, TimeUnit.SECONDS),
                    second.get(30, TimeUnit.SECONDS)
            );

        } finally {

            start.countDown();

            executor.shutdownNow();

            executor.awaitTermination(
                    10,
                    TimeUnit.SECONDS
            );
        }
    }

    private void assertConcurrentStatuses(
            List<MvcResult> results,
            int firstStatus,
            int secondStatus
    ) {

        assertThat(results)
                .extracting(
                        result -> result.getResponse()
                                .getStatus()
                )
                .containsExactlyInAnyOrder(
                        firstStatus,
                        secondStatus
                );
    }

    private void installTokenConsumptionFailure() {

        jdbc.execute("""
                CREATE OR REPLACE FUNCTION test_fail_token_consumption()
                RETURNS trigger
                LANGUAGE plpgsql
                AS $$
                BEGIN
                
                    IF OLD.consumed_at IS NULL
                       AND NEW.consumed_at IS NOT NULL THEN
                
                        RAISE EXCEPTION
                            'TEST_FORCED_TOKEN_CONSUMPTION_FAILURE'
                            USING ERRCODE = '23514';
                
                    END IF;
                
                    RETURN NEW;
                
                END;
                $$;
                """);

        jdbc.execute("""
                CREATE TRIGGER trg_test_fail_token_consumption
                BEFORE UPDATE
                ON public_customer_verifications
                FOR EACH ROW
                EXECUTE FUNCTION test_fail_token_consumption();
                """);
    }

    private void removeTokenConsumptionFailure() {

        jdbc.execute("""
                DROP TRIGGER IF EXISTS
                    trg_test_fail_token_consumption
                ON public_customer_verifications;
                """);

        jdbc.execute("""
                DROP FUNCTION IF EXISTS
                    test_fail_token_consumption();
                """);
    }

    private void removePublicIdempotencyFailure() {

        jdbc.execute("""
                DROP TRIGGER IF EXISTS
                    trg_test_fail_public_idempotency
                ON public_booking_idempotency;
                """);

        jdbc.execute("""
                DROP FUNCTION IF EXISTS
                    test_fail_public_idempotency();
                """);
    }

    private void installRateLimitFailure() {

        jdbc.execute("""
                CREATE OR REPLACE FUNCTION test_fail_rate_limit()
                RETURNS trigger
                LANGUAGE plpgsql
                AS $$
                BEGIN
                
                    RAISE EXCEPTION
                        'TEST_FORCED_RATE_LIMIT_FAILURE'
                        USING ERRCODE = '23514';
                
                    RETURN NEW;
                
                END;
                $$;
                """);

        jdbc.execute("""
                CREATE TRIGGER trg_test_fail_rate_limit
                BEFORE INSERT OR UPDATE
                ON rate_limit_counters
                FOR EACH ROW
                EXECUTE FUNCTION test_fail_rate_limit();
                """);
    }

    private void removeRateLimitFailure() {

        jdbc.execute("""
                DROP TRIGGER IF EXISTS
                    trg_test_fail_rate_limit
                ON rate_limit_counters;
                """);

        jdbc.execute("""
                DROP FUNCTION IF EXISTS
                    test_fail_rate_limit();
                """);
    }

    @Test
    void shouldCreatePublicBookingAndConsumeToken() throws Exception {

        VerifiedToken verification = verifiedToken(primary);

        mvc.perform(
                        request(
                                primary,
                                verification,
                                UUID.randomUUID(),
                                "Primeiro agendamento"
                        )
                )
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.bookingId").isNotEmpty())
                .andExpect(header().string(
                        "Cache-Control",
                        "no-store"
                ));

        assertCounts(primary, 1, 1, 1);

        assertThat(consumed(primary, verification))
                .isTrue();
    }

    @Test
    void shouldReplayWithoutCreatingAnotherBooking()
            throws Exception {

        VerifiedToken verification = verifiedToken(primary);

        UUID key = UUID.randomUUID();

        String first = mvc.perform(
                        request(primary, verification, key, "Teste")
                )
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();

        String second = mvc.perform(
                        request(primary, verification, key, "Teste")
                )
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();

        assertThat(
                mapper.readTree(first).get("bookingId").stringValue()
        ).isEqualTo(
                mapper.readTree(second).get("bookingId").stringValue()
        );

        assertCounts(primary, 1, 1, 1);

        assertThat(consumed(primary, verification))
                .isTrue();
    }

    @Test
    void shouldRejectReplayWithDifferentPayload()
            throws Exception {

        VerifiedToken verification = verifiedToken(primary);

        UUID key = UUID.randomUUID();

        mvc.perform(
                        request(primary, verification, key, "Original")
                )
                .andExpect(status().isCreated());

        mvc.perform(
                        request(primary, verification, key, "Alterado")
                )
                .andExpect(status().isConflict());

        assertCounts(primary, 1, 1, 1);
    }

    @Test
    void shouldRejectConsumedTokenWithAnotherKey()
            throws Exception {

        VerifiedToken verification = verifiedToken(primary);

        mvc.perform(
                        request(
                                primary,
                                verification,
                                UUID.randomUUID(),
                                "Original"
                        )
                )
                .andExpect(status().isCreated());

        mvc.perform(
                        request(
                                primary,
                                verification,
                                UUID.randomUUID(),
                                "Original"
                        )
                )
                .andExpect(status().isBadRequest());

        assertCounts(primary, 1, 1, 1);
    }

    @Test
    void shouldRejectUnknownToken()
            throws Exception {

        VerifiedToken unknown = new VerifiedToken(
                UUID.randomUUID(),
                crypto.generateToken()
        );

        mvc.perform(
                        request(
                                primary,
                                unknown,
                                UUID.randomUUID(),
                                "Teste"
                        )
                )
                .andExpect(status().isBadRequest());

        assertCounts(primary, 0, 0, 0);
    }

    @Test
    void shouldRejectTokenFromAnotherTenant()
            throws Exception {

        Fixture secondary = fixture();

        VerifiedToken verification = verifiedToken(secondary);

        mvc.perform(
                        request(
                                primary,
                                verification,
                                UUID.randomUUID(),
                                "Teste"
                        )
                )
                .andExpect(status().isBadRequest());

        assertCounts(primary, 0, 0, 0);

        assertCounts(secondary, 0, 0, 0);

        assertThat(consumed(secondary, verification))
                .isFalse();
    }

    @Test
    void shouldRejectExpiredToken()
            throws Exception {

        VerifiedToken verification = verifiedToken(primary);

        jdbc.update("""
                        UPDATE public_customer_verifications
                        SET token_expires_at = ?
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                Timestamp.from(Instant.now().minusSeconds(1)),
                primary.tenantId(),
                verification.verificationId()
        );

        mvc.perform(
                        request(
                                primary,
                                verification,
                                UUID.randomUUID(),
                                "Teste"
                        )
                )
                .andExpect(status().isBadRequest());

        assertCounts(primary, 0, 0, 0);

        assertThat(consumed(primary, verification))
                .isFalse();
    }

    @Test
    void shouldRollbackCustomerWhenSlotIsOccupied()
            throws Exception {

        VerifiedToken first = verifiedToken(primary);

        VerifiedToken second = verifiedToken(primary);

        mvc.perform(
                        request(
                                primary,
                                first,
                                UUID.randomUUID(),
                                "Primeiro cliente"
                        )
                )
                .andExpect(status().isCreated());

        mvc.perform(
                        request(
                                primary,
                                second,
                                UUID.randomUUID(),
                                "Segundo cliente"
                        )
                )
                .andExpect(status().isConflict());

        assertCounts(primary, 1, 1, 1);

        assertThat(consumed(primary, first))
                .isTrue();

        assertThat(consumed(primary, second))
                .isFalse();
    }

    @Test
    void shouldRejectSameKeyWithAnotherToken()
            throws Exception {

        VerifiedToken first = verifiedToken(primary);

        VerifiedToken second = verifiedToken(primary);

        UUID key = UUID.randomUUID();

        mvc.perform(
                        request(primary, first, key, "Teste")
                )
                .andExpect(status().isCreated());

        mvc.perform(
                        request(primary, second, key, "Teste")
                )
                .andExpect(status().isConflict());

        assertCounts(primary, 1, 1, 1);

        assertThat(consumed(primary, second))
                .isFalse();
    }

    @Test
    void shouldRejectServiceNotPubliclyVisible()
            throws Exception {

        VerifiedToken verification = verifiedToken(primary);

        jdbc.update("""
                        UPDATE spa_services
                        SET public_visible = FALSE
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                primary.tenantId(),
                primary.serviceId()
        );

        mvc.perform(
                        request(
                                primary,
                                verification,
                                UUID.randomUUID(),
                                "Serviço não publicado"
                        )
                )
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail")
                        .value(
                                "Serviço indisponível para agendamento público."
                        ));

        assertCounts(primary, 0, 0, 0);

        assertThat(consumed(primary, verification))
                .isFalse();
    }

    @Test
    void shouldRejectProfessionalNotPubliclyVisible()
            throws Exception {

        VerifiedToken verification = verifiedToken(primary);

        jdbc.update("""
                        UPDATE professionals
                        SET public_visible = FALSE
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                primary.tenantId(),
                primary.professionalId()
        );

        mvc.perform(
                        request(
                                primary,
                                verification,
                                UUID.randomUUID(),
                                "Profissional não publicado"
                        )
                )
                .andExpect(status().isBadRequest());

        assertCounts(primary, 0, 0, 0);

        assertThat(consumed(primary, verification))
                .isFalse();
    }

    @Test
    void shouldReplayConcurrentRequestsWithSameTokenAndKey()
            throws Exception {

        VerifiedToken verification = verifiedToken(primary);

        UUID key = UUID.randomUUID();

        List<MvcResult> results = executeConcurrently(

                () -> mvc.perform(
                        request(
                                primary,
                                verification,
                                key,
                                "Agendamento concorrente"
                        )
                ).andReturn(),

                () -> mvc.perform(
                        request(
                                primary,
                                verification,
                                key,
                                "Agendamento concorrente"
                        )
                ).andReturn()
        );

        assertConcurrentStatuses(
                results,
                201,
                200
        );

        String firstBookingId = mapper.readTree(
                results.get(0)
                        .getResponse()
                        .getContentAsString()
        ).get("bookingId").stringValue();

        String secondBookingId = mapper.readTree(
                results.get(1)
                        .getResponse()
                        .getContentAsString()
        ).get("bookingId").stringValue();

        assertThat(firstBookingId)
                .isNotBlank()
                .isEqualTo(secondBookingId);

        assertCounts(primary, 1, 1, 1);

        assertThat(consumed(primary, verification))
                .isTrue();
    }

    @Test
    void shouldRejectConcurrentReuseOfTokenWithDifferentKeys()
            throws Exception {

        VerifiedToken verification = verifiedToken(primary);

        UUID firstKey = UUID.randomUUID();

        UUID secondKey = UUID.randomUUID();

        List<MvcResult> results = executeConcurrently(

                () -> mvc.perform(
                        request(
                                primary,
                                verification,
                                firstKey,
                                "Primeira tentativa"
                        )
                ).andReturn(),

                () -> mvc.perform(
                        request(
                                primary,
                                verification,
                                secondKey,
                                "Segunda tentativa"
                        )
                ).andReturn()
        );

        assertConcurrentStatuses(
                results,
                201,
                400
        );

        assertCounts(primary, 1, 1, 1);

        assertThat(consumed(primary, verification))
                .isTrue();
    }

    @Test
    void shouldPreventConcurrentBookingsForSameSlot()
            throws Exception {

        VerifiedToken first = verifiedToken(primary);

        VerifiedToken second = verifiedToken(primary);

        UUID firstKey = UUID.randomUUID();

        UUID secondKey = UUID.randomUUID();

        List<MvcResult> results = executeConcurrently(

                () -> mvc.perform(
                        request(
                                primary,
                                first,
                                firstKey,
                                "Primeiro cliente"
                        )
                ).andReturn(),

                () -> mvc.perform(
                        request(
                                primary,
                                second,
                                secondKey,
                                "Segundo cliente"
                        )
                ).andReturn()
        );

        assertConcurrentStatuses(
                results,
                201,
                409
        );

        assertCounts(primary, 1, 1, 1);

        assertThat(List.of(
                consumed(primary, first),
                consumed(primary, second)
        )).containsExactlyInAnyOrder(
                true,
                false
        );
    }

    @Test
    void shouldPreventConcurrentReuseOfIdempotencyKey()
            throws Exception {

        VerifiedToken first = verifiedToken(primary);

        VerifiedToken second = verifiedToken(primary);

        UUID key = UUID.randomUUID();

        Fixture alternative = new Fixture(
                primary.tenantId(),
                primary.slug(),
                primary.serviceId(),
                primary.professionalId(),
                primary.start().plusSeconds(7200)
        );

        List<MvcResult> results = executeConcurrently(

                () -> mvc.perform(
                        request(
                                primary,
                                first,
                                key,
                                "Primeiro horário"
                        )
                ).andReturn(),

                () -> mvc.perform(
                        request(
                                alternative,
                                second,
                                key,
                                "Segundo horário"
                        )
                ).andReturn()
        );

        assertConcurrentStatuses(
                results,
                201,
                409
        );

        assertCounts(primary, 1, 1, 1);

        assertThat(List.of(
                consumed(primary, first),
                consumed(primary, second)
        )).containsExactlyInAnyOrder(
                true,
                false
        );
    }

    @Test
    void shouldReuseExistingCustomerForAnotherPublicBooking()
            throws Exception {

        String email = "cliente@example.test";

        String phone = "+5511999990001";

        VerifiedToken first = verifiedToken(
                primary,
                "Cliente Original",
                email,
                phone
        );

        mvc.perform(
                        request(
                                primary,
                                first,
                                UUID.randomUUID(),
                                "Primeiro agendamento"
                        )
                )
                .andExpect(status().isCreated());

        UUID originalCustomerId = jdbc.queryForObject("""
                        SELECT id
                        FROM customers
                        WHERE tenant_id = ?
                        """,
                UUID.class,
                primary.tenantId()
        );

        VerifiedToken second = verifiedToken(
                primary,
                "Cliente Original",
                email,
                phone
        );

        Fixture alternative = new Fixture(
                primary.tenantId(),
                primary.slug(),
                primary.serviceId(),
                primary.professionalId(),
                primary.start().plusSeconds(7200)
        );

        mvc.perform(
                        request(
                                alternative,
                                second,
                                UUID.randomUUID(),
                                "Segundo agendamento"
                        )
                )
                .andExpect(status().isCreated());

        assertCounts(primary, 1, 2, 2);

        List<UUID> customerIds = jdbc.queryForList("""
                        SELECT customer_id
                        FROM appointments
                        WHERE tenant_id = ?
                        """,
                UUID.class,
                primary.tenantId()
        );

        assertThat(customerIds)
                .hasSize(2)
                .containsOnly(originalCustomerId);

        assertThat(consumed(primary, first))
                .isTrue();

        assertThat(consumed(primary, second))
                .isTrue();
    }

    @Test
    void shouldRejectPublicBookingInThePast()
            throws Exception {

        VerifiedToken verification = verifiedToken(primary);

        ZonedDateTime past = LocalDate.now(ZONE)
                .minusDays(1)
                .atTime(14, 0)
                .atZone(ZONE);

        Fixture alternative = new Fixture(
                primary.tenantId(),
                primary.slug(),
                primary.serviceId(),
                primary.professionalId(),
                past.toInstant()
        );

        mvc.perform(
                        request(
                                alternative,
                                verification,
                                UUID.randomUUID(),
                                "Agendamento no passado"
                        )
                )
                .andExpect(status().isBadRequest());

        assertCounts(primary, 0, 0, 0);

        assertThat(consumed(primary, verification))
                .isFalse();
    }

    @Test
    void shouldRollbackEverythingWhenTokenConsumptionFails()
            throws Exception {

        VerifiedToken verification = verifiedToken(primary);

        UUID key = UUID.randomUUID();

        try {

            installTokenConsumptionFailure();

            mvc.perform(
                            request(
                                    primary,
                                    verification,
                                    key,
                                    "Falha no consumo do token"
                            )
                    )
                    .andExpect(status().isConflict());

            assertCounts(primary, 0, 0, 0);

            assertThat(consumed(primary, verification))
                    .isFalse();

        } finally {

            removeTokenConsumptionFailure();
        }

        // A mesma operação deve funcionar após
        // a remoção da falha artificial.
        mvc.perform(
                        request(
                                primary,
                                verification,
                                key,
                                "Falha no consumo do token"
                        )
                )
                .andExpect(status().isCreated());

        assertCounts(primary, 1, 1, 1);

        assertThat(consumed(primary, verification))
                .isTrue();
    }

    @Test
    void shouldFindVerificationByTokenHash() {

        VerifiedToken verification = verifiedToken(primary);

        String tokenHash = crypto.hashToken(
                verification.token()
        );

        var result = verifications.findByTokenHash(
                primary.tenantId(),
                tokenHash
        );

        assertThat(result).isPresent();

        var found = result.orElseThrow();

        assertThat(found.id())
                .isEqualTo(verification.verificationId());

        assertThat(found.tenantId())
                .isEqualTo(primary.tenantId());

        assertThat(found.tokenHash())
                .isEqualTo(tokenHash);

        assertThat(found.verifiedAt())
                .isNotNull();

        assertThat(found.consumedAt())
                .isNull();
    }

    @Test
    void shouldNotFindVerificationWithUnknownTokenHash() {

        String unknownHash = crypto.hashToken(
                crypto.generateToken()
        );

        assertThat(
                verifications.findByTokenHash(
                        primary.tenantId(),
                        unknownHash
                )
        ).isEmpty();
    }

    @Test
    void shouldNotFindVerificationFromAnotherTenant() {

        Fixture secondary = fixture();

        VerifiedToken verification = verifiedToken(
                secondary
        );

        String tokenHash = crypto.hashToken(
                verification.token()
        );

        assertThat(
                verifications.findByTokenHash(
                        primary.tenantId(),
                        tokenHash
                )
        ).isEmpty();

        assertThat(
                verifications.findByTokenHash(
                        secondary.tenantId(),
                        tokenHash
                )
        ).isPresent();
    }

    @Test
    void shouldFindConsumedVerificationForIdempotentReplay()
            throws Exception {

        VerifiedToken verification = verifiedToken(primary);

        UUID key = UUID.randomUUID();

        String tokenHash = crypto.hashToken(
                verification.token()
        );

        mvc.perform(
                        request(
                                primary,
                                verification,
                                key,
                                "Agendamento idempotente"
                        )
                )
                .andExpect(status().isCreated());

        var found = verifications.findByTokenHash(
                primary.tenantId(),
                tokenHash
        ).orElseThrow();

        assertThat(found.id())
                .isEqualTo(verification.verificationId());

        assertThat(found.consumedAt())
                .isNotNull();

        mvc.perform(
                        request(
                                primary,
                                verification,
                                key,
                                "Agendamento idempotente"
                        )
                )
                .andExpect(status().isOk());

        assertCounts(primary, 1, 1, 1);
    }

    @Test
    void shouldFindExpiredVerificationWithoutAuthorizingBooking()
            throws Exception {

        VerifiedToken verification = verifiedToken(primary);

        String tokenHash = crypto.hashToken(
                verification.token()
        );

        jdbc.update("""
                    UPDATE public_customer_verifications
                    SET token_expires_at = ?
                    WHERE tenant_id = ?
                      AND id = ?
                    """,
                Timestamp.from(
                        Instant.now().minusSeconds(1)
                ),
                primary.tenantId(),
                verification.verificationId()
        );

        var found = verifications.findByTokenHash(
                primary.tenantId(),
                tokenHash
        ).orElseThrow();

        assertThat(found.tokenExpiresAt())
                .isBefore(Instant.now());

        mvc.perform(
                        request(
                                primary,
                                verification,
                                UUID.randomUUID(),
                                "Token expirado"
                        )
                )
                .andExpect(status().isBadRequest());

        assertCounts(primary, 0, 0, 0);

        assertThat(consumed(primary, verification))
                .isFalse();
    }

    private void installPublicIdempotencyFailure() {

        jdbc.execute("""
                CREATE OR REPLACE FUNCTION test_fail_public_idempotency()
                RETURNS trigger
                LANGUAGE plpgsql
                AS $$
                BEGIN
                
                    RAISE EXCEPTION
                        'TEST_FORCED_PUBLIC_IDEMPOTENCY_FAILURE'
                        USING ERRCODE = '23514';
                
                    RETURN NEW;
                
                END;
                $$;
                """);

        jdbc.execute("""
                CREATE TRIGGER trg_test_fail_public_idempotency
                BEFORE INSERT
                ON public_booking_idempotency
                FOR EACH ROW
                EXECUTE FUNCTION test_fail_public_idempotency();
                """);
    }

    @Test
    void shouldRollbackEverythingWhenPublicIdempotencyFails()
            throws Exception {

        VerifiedToken verification = verifiedToken(primary);

        UUID key = UUID.randomUUID();

        try {

            installPublicIdempotencyFailure();

            mvc.perform(
                            request(
                                    primary,
                                    verification,
                                    key,
                                    "Falha na idempotência"
                            )
                    )
                    .andExpect(status().isConflict());

            assertCounts(primary, 0, 0, 0);

            assertThat(consumed(primary, verification))
                    .isFalse();

        } finally {

            removePublicIdempotencyFailure();
        }

        mvc.perform(
                        request(
                                primary,
                                verification,
                                key,
                                "Falha na idempotência"
                        )
                )
                .andExpect(status().isCreated());

        assertCounts(primary, 1, 1, 1);

        assertThat(consumed(primary, verification))
                .isTrue();
    }

    @Test
    void shouldRejectPublicBookingWhenRateLimitIsExceeded()
            throws Exception {

        VerifiedToken unknown = new VerifiedToken(
                UUID.randomUUID(),
                crypto.generateToken()
        );

        // As primeiras cinco requisições passam pelo
        // rate limiting, mas são rejeitadas pelo token.
        for (int i = 0; i < 5; i++) {

            mvc.perform(
                            request(
                                    primary,
                                    unknown,
                                    UUID.randomUUID(),
                                    "Tentativa inválida"
                            )
                    )
                    .andExpect(status().isBadRequest());
        }

        VerifiedToken valid = verifiedToken(primary);

        // Mesmo com um token válido, a sexta requisição
        // deve ser bloqueada pelo rate limiting.
        MvcResult result = mvc.perform(
                        request(
                                primary,
                                valid,
                                UUID.randomUUID(),
                                "Agendamento bloqueado"
                        )
                )
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code")
                        .value("RATE_LIMIT_EXCEEDED"))
                .andExpect(header().exists("Retry-After"))
                .andExpect(header().string(
                        "Cache-Control",
                        "no-store"
                ))
                .andReturn();

        String retryAfter = result.getResponse()
                .getHeader("Retry-After");

        assertThat(retryAfter).isNotBlank();

        assertThat(Long.parseLong(retryAfter))
                .isBetween(1L, 600L);

        assertCounts(primary, 0, 0, 0);

        assertThat(consumed(primary, valid))
                .isFalse();
    }

    @Test
    void shouldFailClosedWhenPublicBookingRateLimitIsUnavailable()
            throws Exception {

        VerifiedToken verification = verifiedToken(primary);

        UUID key = UUID.randomUUID();

        try {

            installRateLimitFailure();

            mvc.perform(
                            request(
                                    primary,
                                    verification,
                                    key,
                                    "Rate limiting indisponível"
                            )
                    )
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.code")
                            .value("RATE_LIMIT_UNAVAILABLE"))
                    .andExpect(header().string(
                            "Retry-After",
                            "30"
                    ))
                    .andExpect(header().string(
                            "Cache-Control",
                            "no-store"
                    ));

            assertCounts(primary, 0, 0, 0);

            assertThat(consumed(primary, verification))
                    .isFalse();

        } finally {

            removeRateLimitFailure();
        }

        // Verificar recuperação após a indisponibilidade.
        mvc.perform(
                        request(
                                primary,
                                verification,
                                key,
                                "Rate limiting indisponível"
                        )
                )
                .andExpect(status().isCreated());

        assertCounts(primary, 1, 1, 1);

        assertThat(consumed(primary, verification))
                .isTrue();
    }
}
