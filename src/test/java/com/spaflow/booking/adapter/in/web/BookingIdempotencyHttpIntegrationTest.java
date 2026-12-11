package com.spaflow.booking.adapter.in.web;

import com.spaflow.shared.support.TestAuthentication;
import com.spaflow.shared.support.TestJwtKeys;
import org.junit.jupiter.api.AfterEach;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.sql.Time;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Testcontainers
@SpringBootTest(
        properties = "spaflow.booking.expiration.enabled=false"
)
@AutoConfigureMockMvc
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.AFTER_CLASS
)
class BookingIdempotencyHttpIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> postgres =
            new PostgreSQLContainer<>("postgres:17");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {

        registry.add(
                "spring.datasource.url",
                postgres::getJdbcUrl
        );

        registry.add(
                "spring.datasource.username",
                postgres::getUsername
        );

        registry.add(
                "spring.datasource.password",
                postgres::getPassword
        );

        TestJwtKeys.register(registry);
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    ObjectMapper objectMapper;

    private final List<Fixture> fixtures =
            new ArrayList<>();

    private Fixture primary;

    record Fixture(
            UUID tenant,
            UUID user,
            UUID customer,
            UUID professional,
            UUID service,
            Instant start
    ) {
    }

    @BeforeEach
    void setUp() {
        primary = fixture();
    }

    @AfterEach
    void cleanUp() {

        for (Fixture f : fixtures) {

            jdbc.update(
                    "DELETE FROM booking_idempotency WHERE tenant_id = ?",
                    f.tenant()
            );

            jdbc.update(
                    "DELETE FROM appointment_status_history WHERE tenant_id = ?",
                    f.tenant()
            );

            jdbc.update(
                    "DELETE FROM appointment_reschedule_history WHERE tenant_id = ?",
                    f.tenant()
            );

            jdbc.update(
                    "DELETE FROM appointments WHERE tenant_id = ?",
                    f.tenant()
            );

            jdbc.update(
                    "DELETE FROM availability_blocks WHERE tenant_id = ?",
                    f.tenant()
            );

            jdbc.update(
                    "DELETE FROM availability_weekly_hours WHERE tenant_id = ?",
                    f.tenant()
            );

            jdbc.update(
                    "DELETE FROM professional_services WHERE tenant_id = ?",
                    f.tenant()
            );

            jdbc.update(
                    "DELETE FROM professionals WHERE tenant_id = ?",
                    f.tenant()
            );

            jdbc.update(
                    "DELETE FROM spa_services WHERE tenant_id = ?",
                    f.tenant()
            );

            jdbc.update(
                    "DELETE FROM service_categories WHERE tenant_id = ?",
                    f.tenant()
            );

            jdbc.update(
                    "DELETE FROM customers WHERE tenant_id = ?",
                    f.tenant()
            );

            jdbc.update(
                    "DELETE FROM access_user_overrides WHERE tenant_id = ?",
                    f.tenant()
            );

            jdbc.update(
                    "DELETE FROM tenant_memberships WHERE tenant_id = ?",
                    f.tenant()
            );

            jdbc.update(
                    "DELETE FROM tenant_settings WHERE tenant_id = ?",
                    f.tenant()
            );

            jdbc.update(
                    "DELETE FROM tenants WHERE id = ?",
                    f.tenant()
            );

            jdbc.update(
                    "DELETE FROM users WHERE id = ?",
                    f.user()
            );
        }

        fixtures.clear();
    }

    @Test
    void firstRequestReturns201AndPersistsExactlyOnce()
            throws Exception {

        mvc.perform(request(
                        primary,
                        "http-first",
                        "Mensagem inicial"
                ))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNotEmpty());

        assertCounts(primary, 1, 1, 1);
    }

    @Test
    void sameKeyAndPayloadReturns200AndSameBookingId()
            throws Exception {

        String first = mvc.perform(request(
                        primary,
                        "http-repeat",
                        "Mensagem"
                ))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();

        String replay = mvc.perform(request(
                        primary,
                        "http-repeat",
                        "Mensagem"
                ))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();

        assertEquals(
                objectMapper.readTree(first).get("id"),
                objectMapper.readTree(replay).get("id")
        );

        assertCounts(primary, 1, 1, 1);
    }

    @Test
    void sameKeyWithDifferentPayloadReturns409()
            throws Exception {

        mvc.perform(request(
                        primary,
                        "http-conflict",
                        "Mensagem A"
                ))
                .andExpect(status().isCreated());

        mvc.perform(request(
                        primary,
                        "http-conflict",
                        "Mensagem B"
                ))
                .andExpect(status().isConflict());

        assertCounts(primary, 1, 1, 1);
    }

    @Test
    void missingIdempotencyKeyReturns400WithoutPersistence()
            throws Exception {

        mvc.perform(post("/api/v1/bookings")
                        .with(identity(primary))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(primary, "Mensagem")))
                .andExpect(status().isBadRequest());

        assertCounts(primary, 0, 0, 0);
    }

    @Test
    void userWithoutCreatePermissionReturns403WithoutPersistence()
            throws Exception {

        jdbc.update("""
                        DELETE FROM access_user_overrides
                        WHERE tenant_id = ?
                          AND user_id = ?
                          AND permission_code = 'tenant.bookings.create'
                        """,
                primary.tenant(),
                primary.user()
        );

        jdbc.update("""
                        INSERT INTO access_user_overrides (
                            user_id,
                            tenant_id,
                            permission_code,
                            effect
                        )
                        VALUES (?, ?, 'tenant.bookings.create', 'DENY')
                        """,
                primary.user(),
                primary.tenant()
        );

        mvc.perform(request(
                        primary,
                        "http-denied",
                        "Mensagem"
                ))
                .andExpect(status().isForbidden());

        assertCounts(primary, 0, 0, 0);
    }

    @Test
    void missingMembershipReturns403WithoutPersistence()
            throws Exception {

        jdbc.update("""
                        DELETE FROM tenant_memberships
                        WHERE tenant_id = ?
                          AND user_id = ?
                        """,
                primary.tenant(),
                primary.user()
        );

        mvc.perform(request(
                        primary,
                        "http-no-membership",
                        "Mensagem"
                ))
                .andExpect(status().isForbidden());

        assertCounts(primary, 0, 0, 0);
    }

    @Test
    void sameKeyInDifferentTenantsCreatesIndependentBookings()
            throws Exception {

        Fixture other = fixture();

        String first = mvc.perform(request(
                        primary,
                        "http-shared",
                        "Mensagem"
                ))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();

        String second = mvc.perform(request(
                        other,
                        "http-shared",
                        "Mensagem"
                ))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();

        assertNotEquals(
                objectMapper.readTree(first).get("id"),
                objectMapper.readTree(second).get("id")
        );

        assertCounts(primary, 1, 1, 1);
        assertCounts(other, 1, 1, 1);
    }

    @Test
    void customerContextCannotCreateAdministrativeBooking()
            throws Exception {

        mvc.perform(post("/api/v1/bookings")
                        .with(TestAuthentication.customer(
                                primary.user()
                        ))
                        .header(
                                "Idempotency-Key",
                                "http-customer-denied"
                        )
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(primary, "Mensagem")))
                .andExpect(status().isForbidden());

        assertCounts(primary, 0, 0, 0);
    }

    private MockHttpServletRequestBuilder request(
            Fixture f,
            String key,
            String message
    ) throws Exception {

        return post("/api/v1/bookings")
                .with(identity(f))
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(f, message));
    }

    private String body(
            Fixture f,
            String message
    ) throws Exception {

        Map<String, Object> data =
                new LinkedHashMap<>();

        data.put("customerId", f.customer());
        data.put("professionalId", f.professional());
        data.put("serviceId", f.service());
        data.put("start", f.start());
        data.put("customerMessage", message);

        return objectMapper.writeValueAsString(data);
    }

    private RequestPostProcessor identity(Fixture f) {

        return TestAuthentication.tenant(
                f.user(),
                f.tenant(),
                "TENANT_STAFF"
        );
    }

    private void assertCounts(
            Fixture f,
            int bookings,
            int history,
            int idempotency
    ) {

        assertEquals(
                bookings,
                count("appointments", f.tenant())
        );

        assertEquals(
                history,
                count("appointment_status_history", f.tenant())
        );

        assertEquals(
                idempotency,
                count("booking_idempotency", f.tenant())
        );
    }

    private int count(String table, UUID tenant) {

        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM " + table
                        + " WHERE tenant_id = ?",
                Integer.class,
                tenant
        );
    }

    private Fixture fixture() {

        UUID tenant = UUID.randomUUID();
        UUID user = UUID.randomUUID();
        UUID customer = UUID.randomUUID();
        UUID professional = UUID.randomUUID();
        UUID service = UUID.randomUUID();
        UUID category = UUID.randomUUID();

        ZoneId zone = ZoneId.of("America/Sao_Paulo");

        LocalDate date = LocalDate.now(zone)
                .plusDays(7);

        Instant start = date.atTime(14, 0)
                .atZone(zone)
                .toInstant();

        Fixture f = new Fixture(
                tenant,
                user,
                customer,
                professional,
                service,
                start
        );

        fixtures.add(f);

        Timestamp now = Timestamp.from(Instant.now());

        jdbc.update("""
                        INSERT INTO tenants (id, name, slug)
                        VALUES (?, ?, ?)
                        """,
                tenant,
                "SpaFlow HTTP Idempotency",
                "http-idempotency-" + tenant
        );

        jdbc.update("""
                        INSERT INTO users (
                            id,
                            email,
                            password_hash,
                            full_name,
                            status
                        )
                        VALUES (?, ?, ?, ?, 'ACTIVE')
                        """,
                user,
                "idempotency-" + user + "@example.test",
                "test-only",
                "Idempotency User"
        );

        jdbc.update("""
                        INSERT INTO tenant_memberships (
                            tenant_id,
                            user_id,
                            role,
                            status
                        )
                        VALUES (?, ?, 'TENANT_STAFF', 'ACTIVE')
                        """,
                tenant,
                user
        );

        jdbc.update("""
                        INSERT INTO access_user_overrides (
                            user_id,
                            tenant_id,
                            permission_code,
                            effect
                        )
                        VALUES (?, ?, 'tenant.bookings.create', 'ALLOW')
                        """,
                user,
                tenant
        );

        jdbc.update("""
                        INSERT INTO customers (
                            id,
                            tenant_id,
                            full_name,
                            phone
                        )
                        VALUES (?, ?, ?, ?)
                        """,
                customer,
                tenant,
                "Cliente Teste",
                "119" + customer.toString()
                        .replace("-", "")
                        .substring(0, 8)
        );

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
                category,
                tenant,
                "Massagens",
                now,
                now
        );

        jdbc.update("""
                        INSERT INTO spa_services (
                            id,
                            tenant_id,
                            category_id,
                            name,
                            duration_minutes,
                            price,
                            status,
                            created_at,
                            updated_at
                        )
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                service,
                tenant,
                category,
                "Massagem Relaxante",
                60,
                new BigDecimal("150.00"),
                "ACTIVE",
                now,
                now
        );

        jdbc.update("""
                        INSERT INTO professionals (
                            id,
                            tenant_id,
                            full_name,
                            status,
                            created_at,
                            updated_at
                        )
                        VALUES (?, ?, ?, 'ACTIVE', ?, ?)
                        """,
                professional,
                tenant,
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
                tenant,
                professional,
                service,
                now
        );

        for (UUID owner : new UUID[]{null, professional}) {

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
                    tenant,
                    owner,
                    date.getDayOfWeek().getValue(),
                    Time.valueOf("08:00:00"),
                    Time.valueOf("20:00:00")
            );
        }

        return f;
    }
}
