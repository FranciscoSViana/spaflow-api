package com.spaflow.booking.adapter.in.web;

import com.spaflow.booking.application.port.out.BookingPolicyOverrideAuditPort;
import com.spaflow.support.TestSecurityProperties;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

@Testcontainers
@SpringBootTest(
        properties = "spaflow.booking.expiration.enabled=false"
)
@AutoConfigureMockMvc
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.AFTER_CLASS
)
class BookingPolicyOverrideRollbackIntegrationTest {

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

        TestSecurityProperties.register(registry);
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    ObjectMapper objectMapper;

    @MockitoBean
    BookingPolicyOverrideAuditPort auditPort;

    private final List<BookingPolicyOverrideHttpIntegrationTest.Fixture> fixtures = new ArrayList<>();
    private BookingPolicyOverrideHttpIntegrationTest.Fixture primary;

    record Fixture(UUID tenant, UUID user, UUID customer, UUID professional,
                   UUID service, Instant start) {
    }

    @BeforeEach
    void setUp() {
        primary = fixture();
    }

    @AfterEach
    void cleanUp() {
        for (BookingPolicyOverrideHttpIntegrationTest.Fixture f : fixtures) {
            jdbc.update("DELETE FROM booking_policy_override_audit WHERE tenant_id = ?", f.tenant());
            jdbc.update("DELETE FROM booking_idempotency WHERE tenant_id = ?", f.tenant());
            jdbc.update("DELETE FROM appointment_status_history WHERE tenant_id = ?", f.tenant());
            jdbc.update("DELETE FROM appointment_reschedule_history WHERE tenant_id = ?", f.tenant());
            jdbc.update("DELETE FROM appointments WHERE tenant_id = ?", f.tenant());
            jdbc.update("DELETE FROM availability_blocks WHERE tenant_id = ?", f.tenant());
            jdbc.update("DELETE FROM availability_weekly_hours WHERE tenant_id = ?", f.tenant());
            jdbc.update("DELETE FROM professional_services WHERE tenant_id = ?", f.tenant());
            jdbc.update("DELETE FROM professionals WHERE tenant_id = ?", f.tenant());
            jdbc.update("DELETE FROM spa_services WHERE tenant_id = ?", f.tenant());
            jdbc.update("DELETE FROM service_categories WHERE tenant_id = ?", f.tenant());
            jdbc.update("DELETE FROM customers WHERE tenant_id = ?", f.tenant());
            jdbc.update("DELETE FROM access_user_overrides WHERE tenant_id = ?", f.tenant());
            jdbc.update("DELETE FROM tenant_memberships WHERE tenant_id = ?", f.tenant());
            jdbc.update("DELETE FROM tenant_settings WHERE tenant_id = ?", f.tenant());
            jdbc.update("DELETE FROM tenants WHERE id = ?", f.tenant());
            jdbc.update("DELETE FROM users WHERE id = ?", f.user());
        }
        fixtures.clear();
    }


    @Test
    void auditFailureRollsBackBookingHistoryAndIdempotency()
            throws Exception {

        allowOverride(primary);

        doThrow(new IllegalStateException(
                "Falha simulada na persistência da auditoria"
        )).when(auditPort).record(
                eq(primary.tenant()),
                any(UUID.class),
                eq(primary.user()),
                eq("CREATE"),
                eq("Exceção autorizada")
        );

        try {
            assertThrows(
                    jakarta.servlet.ServletException.class,
                    () -> mvc.perform(
                            overrideRequest(
                                    primary,
                                    "override-audit-failure",
                                    "Exceção autorizada"
                            )
                    )
            );

            assertCounts(primary, 0, 0, 0);

            assertEquals(
                    0,
                    count(
                            "booking_policy_override_audit",
                            primary.tenant()
                    )
            );

        } finally {
            reset(auditPort);
        }
    }


    @Test
    void auditFailureRollsBackCancellationAndHistory()
            throws Exception {

        // Permissão para gerenciar agendamentos.
        jdbc.update("""
                INSERT INTO access_user_overrides(
                    user_id, tenant_id, permission_code, effect
                )
                VALUES (?, ?, 'tenant.bookings.manage', 'ALLOW')
                """, primary.user(), primary.tenant());

        allowOverride(primary);

        // Criar agendamento normalmente, antes de configurar o mock.
        String response = mvc.perform(
                        request(
                                primary,
                                "cancel-rollback-" + UUID.randomUUID(),
                                "Agendamento para testar rollback"
                        )
                )
                .andExpect(
                        org.springframework.test.web.servlet.result
                                .MockMvcResultMatchers.status().isCreated()
                )
                .andReturn()
                .getResponse()
                .getContentAsString();

        UUID bookingId = UUID.fromString(
                objectMapper.readTree(response).get("id").stringValue()
        );

        // Colocar agendamento dentro do prazo de exceção.
        Instant start = Instant.now().plusSeconds(3600);

        Timestamp startAt = Timestamp.from(start);
        Timestamp endAt = Timestamp.from(start.plusSeconds(3600));

        jdbc.update("""
                        UPDATE appointments
                        SET start_at = ?,
                            end_at = ?,
                            occupied_start_at = ?,
                            occupied_end_at = ?
                        WHERE id = ? AND tenant_id = ?
                        """,
                startAt, endAt, startAt, endAt,
                bookingId, primary.tenant());

        int historyBefore = count(
                "appointment_status_history",
                primary.tenant()
        );

        // Simular falha na persistência da auditoria.
        doThrow(new IllegalStateException(
                "Falha simulada na auditoria de cancelamento"
        )).when(auditPort).record(
                eq(primary.tenant()),
                eq(bookingId),
                eq(primary.user()),
                eq("CANCEL"),
                eq("Cancelamento excepcional")
        );

        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("overrideRequested", true);
            body.put("overrideReason", "Cancelamento excepcional");

            assertThrows(
                    jakarta.servlet.ServletException.class,
                    () -> mvc.perform(
                            patch(
                                    "/api/v1/bookings/{id}/cancel",
                                    bookingId
                            )
                                    .with(identity(primary))
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(
                                            objectMapper.writeValueAsString(body)
                                    )
                    )
            );

            String persistedStatus = jdbc.queryForObject("""
                            SELECT status
                            FROM appointments
                            WHERE id = ? AND tenant_id = ?
                            """,
                    String.class,
                    bookingId,
                    primary.tenant()
            );

            assertEquals(
                    "PENDING_CONFIRMATION",
                    persistedStatus
            );

            assertEquals(
                    historyBefore,
                    count(
                            "appointment_status_history",
                            primary.tenant()
                    )
            );

            assertEquals(
                    0,
                    count(
                            "booking_policy_override_audit",
                            primary.tenant()
                    )
            );

        } finally {
            reset(auditPort);
        }
    }

    @Test
    void shouldRollbackRescheduleWhenOverrideAuditFails()
            throws Exception {

        // 1. Conceder as permissões necessárias.
        jdbc.update("""
                        INSERT INTO access_user_overrides(
                            user_id,
                            tenant_id,
                            permission_code,
                            effect
                        )
                        VALUES (?, ?, 'tenant.bookings.manage', 'ALLOW')
                        """,
                primary.user(),
                primary.tenant()
        );

        allowOverride(primary);

        // 2. Criar um agendamento normalmente.
        String response = mvc.perform(
                        request(
                                primary,
                                "reschedule-rollback-" + UUID.randomUUID(),
                                "Agendamento para testar rollback"
                        )
                )
                .andExpect(
                        org.springframework.test.web.servlet.result
                                .MockMvcResultMatchers.status().isCreated()
                )
                .andReturn()
                .getResponse()
                .getContentAsString();

        UUID bookingId = UUID.fromString(
                objectMapper.readTree(response).get("id").stringValue()
        );

        // 3. Colocar o horário original dentro da janela
        // de antecedência mínima.
        Instant originalStart = Instant.now()
                .truncatedTo(java.time.temporal.ChronoUnit.MICROS)
                .plusSeconds(3600);

        Instant originalEnd = originalStart.plusSeconds(3600);

        jdbc.update("""
                        UPDATE appointments
                        SET start_at = ?,
                            end_at = ?,
                            occupied_start_at = ?,
                            occupied_end_at = ?
                        WHERE id = ? AND tenant_id = ?
                        """,
                Timestamp.from(originalStart),
                Timestamp.from(originalEnd),
                Timestamp.from(originalStart),
                Timestamp.from(originalEnd),
                bookingId,
                primary.tenant()
        );

        // 4. Novo horário dentro da disponibilidade semanal.
        Instant requestedStart = primary.start().plusSeconds(7200);

        int historyBefore = count(
                "appointment_reschedule_history",
                primary.tenant()
        );

        int auditBefore = count(
                "booking_policy_override_audit",
                primary.tenant()
        );

        String overrideReason = "Reagendamento excepcional";

        // 5. Simular falha exclusivamente na auditoria RESCHEDULE.
        doThrow(new IllegalStateException(
                "Falha simulada na auditoria de reagendamento"
        )).when(auditPort).record(
                eq(primary.tenant()),
                eq(bookingId),
                eq(primary.user()),
                eq("RESCHEDULE"),
                eq(overrideReason)
        );

        try {

            Map<String, Object> body = new LinkedHashMap<>();

            body.put("start", requestedStart);
            body.put("reason", "Cliente solicitou novo horário");
            body.put("overrideRequested", true);
            body.put("overrideReason", overrideReason);

            // 6. A falha deve ser propagada.
            assertThrows(
                    jakarta.servlet.ServletException.class,
                    () -> mvc.perform(
                            patch(
                                    "/api/v1/bookings/{id}/reschedule",
                                    bookingId
                            )
                                    .with(identity(primary))
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(
                                            objectMapper.writeValueAsString(body)
                                    )
                    )
            );

            // 7. O horário original deve permanecer persistido.
            Instant persistedStart = Objects.requireNonNull(
                    jdbc.queryForObject("""
                                    SELECT start_at
                                    FROM appointments
                                    WHERE id = ? AND tenant_id = ?
                                    """,
                            Timestamp.class,
                            bookingId,
                            primary.tenant()
                    )
            ).toInstant();

            assertEquals(
                    originalStart,
                    persistedStart
            );

            // 8. Nenhum histórico adicional pode ser persistido.
            assertEquals(
                    historyBefore,
                    count(
                            "appointment_reschedule_history",
                            primary.tenant()
                    )
            );

            // 9. Nenhuma auditoria deve ser persistida.
            assertEquals(
                    auditBefore,
                    count(
                            "booking_policy_override_audit",
                            primary.tenant()
                    )
            );

        } finally {

            reset(auditPort);
        }
    }

    private void allowOverride(BookingPolicyOverrideHttpIntegrationTest.Fixture f) {
        jdbc.update("INSERT INTO access_user_overrides(user_id,tenant_id,permission_code,effect) " +
                        "VALUES (?,?,'tenant.bookings.policy.override','ALLOW')",
                f.user(), f.tenant());
    }

    private MockHttpServletRequestBuilder overrideRequest(
            BookingPolicyOverrideHttpIntegrationTest.Fixture f, String key, String reason) throws Exception {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("customerId", f.customer());
        data.put("professionalId", f.professional());
        data.put("serviceId", f.service());
        data.put("start", f.start());
        data.put("customerMessage", "Agendamento com exceção");
        data.put("overrideRequested", true);
        data.put("overrideReason", reason);
        return post("/api/v1/bookings")
                .with(identity(f))
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(data));
    }

    private MockHttpServletRequestBuilder request(
            BookingPolicyOverrideHttpIntegrationTest.Fixture f, String key, String message) throws Exception {
        return post("/api/v1/bookings")
                .with(identity(f))
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(f, message));
    }

    private String body(BookingPolicyOverrideHttpIntegrationTest.Fixture f, String message) throws Exception {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("customerId", f.customer());
        data.put("professionalId", f.professional());
        data.put("serviceId", f.service());
        data.put("start", f.start());
        data.put("customerMessage", message);
        return objectMapper.writeValueAsString(data);
    }

    private org.springframework.test.web.servlet.request.RequestPostProcessor identity(BookingPolicyOverrideHttpIntegrationTest.Fixture f) {
        return jwt().jwt(token -> token.subject(f.user().toString())
                .claim("tenant_id", f.tenant().toString()));
    }

    private void assertCounts(BookingPolicyOverrideHttpIntegrationTest.Fixture f, int bookings, int history, int idempotency) {
        assertEquals(bookings, count("appointments", f.tenant()));
        assertEquals(history, count("appointment_status_history", f.tenant()));
        assertEquals(idempotency, count("booking_idempotency", f.tenant()));
    }

    private int count(String table, UUID tenant) {
        // Nomes de tabela constantes e internos aos testes.
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE tenant_id = ?",
                Integer.class, tenant);
    }

    private BookingPolicyOverrideHttpIntegrationTest.Fixture fixture() {
        UUID tenant = UUID.randomUUID();
        UUID user = UUID.randomUUID();
        UUID customer = UUID.randomUUID();
        UUID professional = UUID.randomUUID();
        UUID service = UUID.randomUUID();
        UUID category = UUID.randomUUID();
        LocalDate date = LocalDate.now(ZoneId.of("America/Sao_Paulo")).plusDays(7);
        Instant start = date.atTime(14, 0).atZone(ZoneId.of("America/Sao_Paulo")).toInstant();
        BookingPolicyOverrideHttpIntegrationTest.Fixture f = new BookingPolicyOverrideHttpIntegrationTest.Fixture(tenant, user, customer, professional, service, start);
        fixtures.add(f);
        Timestamp now = Timestamp.from(Instant.now());
        jdbc.update("INSERT INTO tenants(id,name,slug) VALUES (?,?,?)",
                tenant, "SpaFlow HTTP Idempotency", "http-idempotency-" + tenant);
        jdbc.update("INSERT INTO users(id,email,password_hash,full_name,status) VALUES (?,?,?,?,'ACTIVE')",
                user, "idempotency-" + user + "@example.test", "test-only", "Idempotency User");
        jdbc.update("INSERT INTO tenant_memberships(tenant_id,user_id,role,status) VALUES (?,?,'TENANT_STAFF','ACTIVE')",
                tenant, user);
        jdbc.update("INSERT INTO access_user_overrides(user_id,tenant_id,permission_code,effect) VALUES (?,?,'tenant.bookings.create','ALLOW')",
                user, tenant);
        jdbc.update("INSERT INTO customers(id,tenant_id,full_name,phone) VALUES (?,?,?,?)",
                customer, tenant, "Cliente Teste", "119" + customer.toString().replace("-", "").substring(0, 8));
        jdbc.update("INSERT INTO service_categories(id,tenant_id,name,active,created_at,updated_at) VALUES (?,?,?,TRUE,?,?)",
                category, tenant, "Massagens", now, now);
        jdbc.update("INSERT INTO spa_services(id,tenant_id,category_id,name,duration_minutes,price,status,created_at,updated_at) VALUES (?,?,?,?,?,?,?,?,?)",
                service, tenant, category, "Massagem Relaxante", 60, new BigDecimal("150.00"), "ACTIVE", now, now);
        jdbc.update("INSERT INTO professionals(id,tenant_id,full_name,status,created_at,updated_at) VALUES (?,?,?,'ACTIVE',?,?)",
                professional, tenant, "Profissional Teste", now, now);
        jdbc.update("INSERT INTO professional_services(tenant_id,professional_id,service_id,created_at) VALUES (?,?,?,?)",
                tenant, professional, service, now);
        for (UUID owner : new UUID[]{null, professional}) {
            jdbc.update("INSERT INTO availability_weekly_hours(id,tenant_id,professional_id,day_of_week,start_time,end_time) VALUES (?,?,?,?,?,?)",
                    UUID.randomUUID(), tenant, owner, date.getDayOfWeek().getValue(),
                    Time.valueOf("08:00:00"), Time.valueOf("20:00:00"));
        }
        return f;
    }
}
