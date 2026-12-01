package com.spaflow.booking.adapter.in.web;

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
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Testcontainers
@SpringBootTest(properties = "spaflow.booking.expiration.enabled=false")
@AutoConfigureMockMvc
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.AFTER_CLASS
)
class BookingPolicyOverrideHttpIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);

        TestJwtKeys.register(registry);
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    ObjectMapper objectMapper;

    private final List<Fixture> fixtures = new ArrayList<>();
    private Fixture primary;

    record Fixture(UUID tenant, UUID user, UUID customer, UUID professional,
                   UUID service, Instant start) {
    }

    @BeforeEach
    void setUp() {
        primary = fixture();
    }

    @AfterEach
    void cleanUp() {
        for (Fixture f : fixtures) {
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
    void authorizedOverrideCreatesBookingAndAudit() throws Exception {
        allowOverride(primary);
        mvc.perform(overrideRequest(primary, "override-create", "Autorizado pela gerência"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNotEmpty());
        assertCounts(primary, 1, 1, 1);
        assertEquals(1, count("booking_policy_override_audit", primary.tenant()));
        assertEquals("Autorizado pela gerência", jdbc.queryForObject(
                "SELECT reason FROM booking_policy_override_audit WHERE tenant_id = ?",
                String.class, primary.tenant()));
        assertEquals("CREATE", jdbc.queryForObject(
                "SELECT operation FROM booking_policy_override_audit WHERE tenant_id = ?",
                String.class, primary.tenant()));
        assertEquals(primary.user(), jdbc.queryForObject(
                "SELECT actor_user_id FROM booking_policy_override_audit WHERE tenant_id = ?",
                UUID.class, primary.tenant()));
    }

    @Test
    void overrideWithoutPermissionReturns403AndPersistsNothing() throws Exception {
        mvc.perform(overrideRequest(primary, "override-denied", "Sem permissão"))
                .andExpect(status().isForbidden());
        assertCounts(primary, 0, 0, 0);
        assertEquals(0, count("booking_policy_override_audit", primary.tenant()));
    }

    @Test
    void overrideWithoutReasonReturns400AndPersistsNothing() throws Exception {
        allowOverride(primary);
        mvc.perform(overrideRequest(primary, "override-no-reason", null))
                .andExpect(status().isBadRequest());
        assertCounts(primary, 0, 0, 0);
        assertEquals(0, count("booking_policy_override_audit", primary.tenant()));
    }

    @Test
    void replayDoesNotDuplicateAudit() throws Exception {
        allowOverride(primary);
        String first = mvc.perform(overrideRequest(primary, "override-replay", "Motivo registrado"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String second = mvc.perform(overrideRequest(primary, "override-replay", "Motivo registrado"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertEquals(objectMapper.readTree(first).get("id"), objectMapper.readTree(second).get("id"));
        assertCounts(primary, 1, 1, 1);
        assertEquals(1, count("booking_policy_override_audit", primary.tenant()));
    }

    @Test
    void differentOverrideReasonWithSameKeyReturns409() throws Exception {
        allowOverride(primary);
        mvc.perform(overrideRequest(primary, "override-conflict", "Motivo A"))
                .andExpect(status().isCreated());
        mvc.perform(overrideRequest(primary, "override-conflict", "Motivo B"))
                .andExpect(status().isConflict());
        assertCounts(primary, 1, 1, 1);
        assertEquals(1, count("booking_policy_override_audit", primary.tenant()));
    }

    @Test
    void overridePermissionFromAnotherTenantCannotBeUsed() throws Exception {
        Fixture other = fixture();
        allowOverride(other);
        mvc.perform(overrideRequest(primary, "override-other-tenant", "Permissão de outro tenant"))
                .andExpect(status().isForbidden());
        assertCounts(primary, 0, 0, 0);
        assertEquals(0, count("booking_policy_override_audit", primary.tenant()));
    }

    @Test
    void cancellationWithoutOverrideAfterDeadlineReturns409()
            throws Exception {

        allowManage(primary);

        UUID bookingId = createBookingForCancellation(primary);

        moveBookingStart(
                bookingId,
                Instant.now().plusSeconds(3600)
        );

        mvc.perform(cancelRequest(
                        primary,
                        bookingId,
                        false,
                        null
                ))
                .andExpect(status().isConflict());

        assertEquals(
                "PENDING_CONFIRMATION",
                bookingStatus(bookingId)
        );

        assertEquals(
                0,
                count("booking_policy_override_audit", primary.tenant())
        );
    }

    @Test
    void authorizedCancellationPersistsAudit()
            throws Exception {

        allowManage(primary);
        allowOverride(primary);

        UUID bookingId = createBookingForCancellation(primary);

        moveBookingStart(
                bookingId,
                Instant.now().plusSeconds(3600)
        );

        mvc.perform(cancelRequest(
                        primary,
                        bookingId,
                        true,
                        "Cancelamento autorizado pela gerência"
                ))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        assertEquals("CANCELLED", bookingStatus(bookingId));

        assertEquals(
                1,
                count("booking_policy_override_audit", primary.tenant())
        );

        assertEquals(
                "CANCEL",
                jdbc.queryForObject("""
                                SELECT operation
                                FROM booking_policy_override_audit
                                WHERE tenant_id = ?
                                """,
                        String.class,
                        primary.tenant())
        );

        assertEquals(
                "Cancelamento autorizado pela gerência",
                jdbc.queryForObject("""
                                SELECT reason
                                FROM booking_policy_override_audit
                                WHERE tenant_id = ?
                                """,
                        String.class,
                        primary.tenant())
        );
    }

    @Test
    void cancellationOverrideWithoutPermissionReturns403()
            throws Exception {

        allowManage(primary);

        UUID bookingId = createBookingForCancellation(primary);

        moveBookingStart(
                bookingId,
                Instant.now().plusSeconds(3600)
        );

        mvc.perform(cancelRequest(
                        primary,
                        bookingId,
                        true,
                        "Solicitação administrativa"
                ))
                .andExpect(status().isForbidden());

        assertEquals(
                "PENDING_CONFIRMATION",
                bookingStatus(bookingId)
        );
    }

    @Test
    void cancellationOverrideWithoutReasonReturns400()
            throws Exception {

        allowManage(primary);
        allowOverride(primary);

        UUID bookingId = createBookingForCancellation(primary);

        moveBookingStart(
                bookingId,
                Instant.now().plusSeconds(3600)
        );

        mvc.perform(cancelRequest(
                        primary,
                        bookingId,
                        true,
                        null
                ))
                .andExpect(status().isBadRequest());

        assertEquals(
                "PENDING_CONFIRMATION",
                bookingStatus(bookingId)
        );
    }

    @Test
    void cancellationOverrideCannotCancelStartedBooking()
            throws Exception {

        allowManage(primary);
        allowOverride(primary);

        UUID bookingId = createBookingForCancellation(primary);

        moveBookingStart(
                bookingId,
                Instant.now().minusSeconds(3600)
        );

        mvc.perform(cancelRequest(
                        primary,
                        bookingId,
                        true,
                        "Cancelamento excepcional"
                ))
                .andExpect(status().isConflict());

        assertEquals(
                "PENDING_CONFIRMATION",
                bookingStatus(bookingId)
        );

        assertEquals(
                0,
                count("booking_policy_override_audit", primary.tenant())
        );
    }

    @Test
    void normalRescheduleWithinDeadlineDoesNotCreateOverrideAudit()
            throws Exception {

        allowManage(primary);

        UUID bookingId = createBookingForReschedule(primary);

        Instant requestedStart = availableRescheduleStart(primary);

        mvc.perform(rescheduleRequest(
                        primary,
                        bookingId,
                        requestedStart,
                        false,
                        null
                ))
                .andExpect(status().isOk());

        assertEquals(
                requestedStart,
                persistedBookingStart(bookingId)
        );

        assertEquals(
                1,
                count(
                        "appointment_reschedule_history",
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
    }

    @Test
    void authorizedReschedulePersistsOverrideAudit()
            throws Exception {

        allowManage(primary);
        allowOverride(primary);

        UUID bookingId = createBookingForReschedule(primary);

        moveBookingStart(
                bookingId,
                Instant.now().plusSeconds(3600)
        );

        Instant requestedStart = availableRescheduleStart(primary);

        mvc.perform(rescheduleRequest(
                        primary,
                        bookingId,
                        requestedStart,
                        true,
                        "Reagendamento excepcional autorizado"
                ))
                .andExpect(status().isOk());

        assertEquals(
                requestedStart,
                persistedBookingStart(bookingId)
        );

        assertEquals(
                1,
                count(
                        "appointment_reschedule_history",
                        primary.tenant()
                )
        );

        assertEquals(
                1,
                count(
                        "booking_policy_override_audit",
                        primary.tenant()
                )
        );

        assertEquals(
                "RESCHEDULE",
                jdbc.queryForObject("""
                                SELECT operation
                                FROM booking_policy_override_audit
                                WHERE tenant_id = ?
                                """,
                        String.class,
                        primary.tenant()
                )
        );

        assertEquals(
                "Reagendamento excepcional autorizado",
                jdbc.queryForObject("""
                                SELECT reason
                                FROM booking_policy_override_audit
                                WHERE tenant_id = ?
                                """,
                        String.class,
                        primary.tenant()
                )
        );
    }

    @Test
    void rescheduleOverrideWithoutReasonReturns400()
            throws Exception {

        allowManage(primary);
        allowOverride(primary);

        UUID bookingId = createBookingForReschedule(primary);

        Instant originalStart = persistedBookingStart(bookingId);

        mvc.perform(rescheduleRequest(
                        primary,
                        bookingId,
                        availableRescheduleStart(primary),
                        true,
                        null
                ))
                .andExpect(status().isBadRequest());

        assertEquals(
                originalStart,
                persistedBookingStart(bookingId)
        );

        assertEquals(
                0,
                count(
                        "booking_policy_override_audit",
                        primary.tenant()
                )
        );
    }

    @Test
    void rescheduleOverrideWithoutPermissionReturns403()
            throws Exception {

        allowManage(primary);

        UUID bookingId = createBookingForReschedule(primary);

        Instant originalStart = persistedBookingStart(bookingId);

        mvc.perform(rescheduleRequest(
                        primary,
                        bookingId,
                        availableRescheduleStart(primary),
                        true,
                        "Exceção sem permissão"
                ))
                .andExpect(status().isForbidden());

        assertEquals(
                originalStart,
                persistedBookingStart(bookingId)
        );

        assertEquals(
                0,
                count(
                        "booking_policy_override_audit",
                        primary.tenant()
                )
        );
    }

    @Test
    void rescheduleWithoutOverrideAfterDeadlineReturns409()
            throws Exception {

        allowManage(primary);

        UUID bookingId = createBookingForReschedule(primary);

        Instant currentStart = Instant.now()
                .truncatedTo(java.time.temporal.ChronoUnit.MICROS)
                .plusSeconds(3600);

        moveBookingStart(bookingId, currentStart);

        mvc.perform(rescheduleRequest(
                        primary,
                        bookingId,
                        availableRescheduleStart(primary),
                        false,
                        null
                ))
                .andExpect(status().isConflict());

        assertEquals(
                currentStart,
                persistedBookingStart(bookingId)
        );

        assertEquals(
                0,
                count(
                        "appointment_reschedule_history",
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
    }

    private void allowOverride(Fixture f) {
        jdbc.update("INSERT INTO access_user_overrides(user_id,tenant_id,permission_code,effect) " +
                        "VALUES (?,?,'tenant.bookings.policy.override','ALLOW')",
                f.user(), f.tenant());
    }

    private MockHttpServletRequestBuilder overrideRequest(
            Fixture f, String key, String reason) throws Exception {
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
            Fixture f, String key, String message) throws Exception {
        return post("/api/v1/bookings")
                .with(identity(f))
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(f, message));
    }

    private String body(Fixture f, String message) throws Exception {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("customerId", f.customer());
        data.put("professionalId", f.professional());
        data.put("serviceId", f.service());
        data.put("start", f.start());
        data.put("customerMessage", message);
        return objectMapper.writeValueAsString(data);
    }

    private org.springframework.test.web.servlet.request.RequestPostProcessor identity(Fixture f) {
        return jwt().jwt(token -> token.subject(f.user().toString())
                .claim("tenant_id", f.tenant().toString()));
    }

    private void assertCounts(Fixture f, int bookings, int history, int idempotency) {
        assertEquals(bookings, count("appointments", f.tenant()));
        assertEquals(history, count("appointment_status_history", f.tenant()));
        assertEquals(idempotency, count("booking_idempotency", f.tenant()));
    }

    private int count(String table, UUID tenant) {
        // Nomes de tabela constantes e internos aos testes.
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE tenant_id = ?",
                Integer.class, tenant);
    }

    private Fixture fixture() {
        UUID tenant = UUID.randomUUID();
        UUID user = UUID.randomUUID();
        UUID customer = UUID.randomUUID();
        UUID professional = UUID.randomUUID();
        UUID service = UUID.randomUUID();
        UUID category = UUID.randomUUID();
        LocalDate date = LocalDate.now(ZoneId.of("America/Sao_Paulo")).plusDays(7);
        Instant start = date.atTime(14, 0).atZone(ZoneId.of("America/Sao_Paulo")).toInstant();
        Fixture f = new Fixture(tenant, user, customer, professional, service, start);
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


    private void allowManage(Fixture f) {
        jdbc.update("""
                INSERT INTO access_user_overrides(
                    user_id, tenant_id, permission_code, effect
                )
                VALUES (?, ?, 'tenant.bookings.manage', 'ALLOW')
                """, f.user(), f.tenant());
    }

    private UUID createBookingForCancellation(Fixture f)
            throws Exception {

        String response = mvc.perform(
                        request(
                                f,
                                "cancel-setup-" + UUID.randomUUID(),
                                "Agendamento para teste de cancelamento"
                        )
                )
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();

        return UUID.fromString(
                objectMapper.readTree(response)
                        .get("id")
                        .stringValue()
        );
    }

    private void moveBookingStart(UUID bookingId, Instant start) {
        Timestamp startAt = Timestamp.from(start);
        Timestamp endAt = Timestamp.from(
                start.plus(60, java.time.temporal.ChronoUnit.MINUTES)
        );

        jdbc.update("""
                        UPDATE appointments
                        SET start_at = ?,
                            end_at = ?,
                            occupied_start_at = ?,
                            occupied_end_at = ?
                        WHERE id = ?
                        """,
                startAt, endAt, startAt, endAt, bookingId);
    }

    private MockHttpServletRequestBuilder cancelRequest(
            Fixture f,
            UUID bookingId,
            boolean overrideRequested,
            String reason
    ) throws Exception {

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("overrideRequested", overrideRequested);
        data.put("overrideReason", reason);

        return patch("/api/v1/bookings/{id}/cancel", bookingId)
                .with(identity(f))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(data));
    }

    private String bookingStatus(UUID bookingId) {
        return jdbc.queryForObject(
                "SELECT status FROM appointments WHERE id = ?",
                String.class,
                bookingId
        );
    }

    private UUID createBookingForReschedule(Fixture f)
            throws Exception {

        return createBookingForCancellation(f);
    }

    private Instant availableRescheduleStart(Fixture f) {

        return f.start().plusSeconds(2 * 3600);
    }

    private MockHttpServletRequestBuilder rescheduleRequest(
            Fixture f,
            UUID bookingId,
            Instant requestedStart,
            boolean overrideRequested,
            String overrideReason
    ) throws Exception {

        Map<String, Object> data = new LinkedHashMap<>();

        data.put("start", requestedStart);
        data.put("reason", "Cliente solicitou reagendamento");
        data.put("overrideRequested", overrideRequested);
        data.put("overrideReason", overrideReason);

        return patch(
                "/api/v1/bookings/{id}/reschedule",
                bookingId
        )
                .with(identity(f))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(data));
    }

    private Instant persistedBookingStart(UUID bookingId) {

        Timestamp timestamp = jdbc.queryForObject("""
                        SELECT start_at
                        FROM appointments
                        WHERE id = ?
                        """,
                Timestamp.class,
                bookingId
        );

        return java.util.Objects.requireNonNull(timestamp)
                .toInstant();
    }
}
