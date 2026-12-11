package com.spaflow.booking.adapter.in.web;

import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.domain.model.BookingStatus;
import com.spaflow.shared.support.TestAuthentication;
import com.spaflow.support.TestSecurityProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Teste de isolamento real: sem @MockitoBean,
 * com PostgreSQL e casos de uso reais.
 * <p>
 * TestAuthentication injeta um principal de teste.
 * A validação criptográfica do JWT fica fora deste escopo.
 */
@Testcontainers
@SpringBootTest(
        properties = "spaflow.booking.expiration.enabled=false"
)
@AutoConfigureMockMvc
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.AFTER_CLASS
)
class BookingTenantIsolationIntegrationTest {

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
    BookingRepositoryPort bookings;

    private UUID tenantA, tenantB;
    private UUID userA, userB;
    private UUID bookingA, bookingB;

    @BeforeEach
    void setUp() {

        tenantA = UUID.randomUUID();
        tenantB = UUID.randomUUID();

        userA = UUID.randomUUID();
        userB = UUID.randomUUID();

        insertTenant(tenantA);
        insertTenant(tenantB);

        insertUser(userA);
        insertUser(userB);

        grantRead(tenantA, userA);
        grantRead(tenantB, userB);

        grantManage(tenantA, userA);

        bookingA = insertBooking(tenantA);
        bookingB = insertBooking(tenantB);
    }

    @AfterEach
    void cleanUp() {

        if (tenantA == null) {
            return;
        }

        for (UUID tenant : new UUID[]{tenantA, tenantB}) {

            jdbc.update(
                    "DELETE FROM appointment_status_history WHERE tenant_id = ?",
                    tenant
            );

            jdbc.update(
                    "DELETE FROM appointment_reschedule_history WHERE tenant_id = ?",
                    tenant
            );

            jdbc.update(
                    "DELETE FROM appointments WHERE tenant_id = ?",
                    tenant
            );

            jdbc.update(
                    "DELETE FROM professional_services WHERE tenant_id = ?",
                    tenant
            );

            jdbc.update(
                    "DELETE FROM professionals WHERE tenant_id = ?",
                    tenant
            );

            jdbc.update(
                    "DELETE FROM spa_services WHERE tenant_id = ?",
                    tenant
            );

            jdbc.update(
                    "DELETE FROM service_categories WHERE tenant_id = ?",
                    tenant
            );

            jdbc.update(
                    "DELETE FROM customers WHERE tenant_id = ?",
                    tenant
            );

            jdbc.update(
                    "DELETE FROM access_user_overrides WHERE tenant_id = ?",
                    tenant
            );

            jdbc.update(
                    "DELETE FROM tenant_memberships WHERE tenant_id = ?",
                    tenant
            );

            jdbc.update(
                    "DELETE FROM tenant_settings WHERE tenant_id = ?",
                    tenant
            );

            jdbc.update(
                    "DELETE FROM tenants WHERE id = ?",
                    tenant
            );
        }

        jdbc.update(
                "DELETE FROM users WHERE id IN (?, ?)",
                userA,
                userB
        );
    }

    @Test
    void listMustContainOnlyBookingsOfAuthenticatedTenant()
            throws Exception {

        mvc.perform(
                        get("/api/v1/bookings")
                                .with(identity(userA, tenantA))
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$[0].id")
                                .value(bookingA.toString())
                )
                .andExpect(
                        jsonPath("$.length()").value(1)
                );

        mvc.perform(
                        get("/api/v1/bookings")
                                .with(identity(userB, tenantB))
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$[0].id")
                                .value(bookingB.toString())
                )
                .andExpect(
                        jsonPath("$.length()").value(1)
                );
    }

    @Test
    void foreignBookingMustReturn404EvenWithReadPermission()
            throws Exception {

        mvc.perform(
                        get("/api/v1/bookings/{id}", bookingB)
                                .with(identity(userA, tenantA))
                )
                .andExpect(status().isNotFound());

        mvc.perform(
                        get("/api/v1/bookings/{id}", bookingA)
                                .with(identity(userB, tenantB))
                )
                .andExpect(status().isNotFound());
    }

    @Test
    void foreignBookingHistoryMustNotBeAccessible()
            throws Exception {

        mvc.perform(
                        get(
                                "/api/v1/bookings/{id}/history",
                                bookingB
                        ).with(identity(userA, tenantA))
                )
                .andExpect(status().isNotFound());

        mvc.perform(
                        get(
                                "/api/v1/bookings/{id}/reschedules",
                                bookingB
                        ).with(identity(userA, tenantA))
                )
                .andExpect(status().isNotFound());
    }

    @Test
    void switchingTenantClaimWithoutMembershipMustReturn403()
            throws Exception {

        mvc.perform(
                        get("/api/v1/bookings/{id}", bookingB)
                                .with(identity(userA, tenantB))
                )
                .andExpect(status().isForbidden());
    }

    @Test
    void readerCannotMutateOwnOrForeignBooking()
            throws Exception {

        for (UUID id : new UUID[]{bookingB, bookingA}) {

            mvc.perform(
                            patch(
                                    "/api/v1/bookings/{id}/confirm",
                                    id
                            ).with(identity(userB, tenantB))
                    )
                    .andExpect(status().isForbidden());
        }

        assertEquals(
                "PENDING_CONFIRMATION",
                statusOf(bookingA)
        );

        assertEquals(
                "PENDING_CONFIRMATION",
                statusOf(bookingB)
        );

        assertEquals(0, historyCount(tenantA));
        assertEquals(0, historyCount(tenantB));
    }

    @Test
    void managerCannotChangeForeignBookingThroughAnyStatusEndpoint()
            throws Exception {

        for (String operation : new String[]{
                "confirm",
                "cancel",
                "complete",
                "no-show"
        }) {

            mvc.perform(
                            patch(
                                    "/api/v1/bookings/{id}/"
                                            + operation,
                                    bookingB
                            ).with(identity(userA, tenantA))
                    )
                    .andExpect(status().isNotFound());
        }

        assertForeignBookingUnchanged();
    }

    @Test
    void managerCannotRescheduleForeignBooking()
            throws Exception {

        Instant newStart =
                Instant.now().plusSeconds(8 * 86400L);

        String json = "{\"start\":\""
                + newStart
                + "\",\"reason\":\"tentativa entre tenants\"}";

        mvc.perform(
                        patch(
                                "/api/v1/bookings/{id}/reschedule",
                                bookingB
                        )
                                .with(identity(userA, tenantA))
                                .contentType(
                                        org.springframework.http
                                                .MediaType.APPLICATION_JSON
                                )
                                .content(json)
                )
                .andExpect(status().isNotFound());

        assertForeignBookingUnchanged();
    }

    @Test
    void managerCanConfirmOwnBooking()
            throws Exception {

        mvc.perform(
                        patch(
                                "/api/v1/bookings/{id}/confirm",
                                bookingA
                        ).with(identity(userA, tenantA))
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.status").value("CONFIRMED")
                );

        assertEquals(
                "CONFIRMED",
                statusOf(bookingA)
        );

        assertEquals(
                "PENDING_CONFIRMATION",
                statusOf(bookingB)
        );

        assertEquals(0, historyCount(tenantB));
    }

    private void assertForeignBookingUnchanged() {

        assertEquals(
                "PENDING_CONFIRMATION",
                statusOf(bookingB)
        );

        assertEquals(0, historyCount(tenantB));

        assertEquals(
                0,
                jdbc.queryForObject("""
                                SELECT COUNT(*)
                                FROM appointment_reschedule_history
                                WHERE tenant_id = ?
                                  AND appointment_id = ?
                                """,
                        Integer.class,
                        tenantB,
                        bookingB
                )
        );
    }

    private void grantManage(
            UUID tenant,
            UUID user
    ) {

        jdbc.update("""
                        INSERT INTO access_user_overrides (
                            user_id,
                            tenant_id,
                            permission_code,
                            effect
                        )
                        VALUES (
                            ?, ?,
                            'tenant.bookings.manage',
                            'ALLOW'
                        )
                        """,
                user,
                tenant
        );
    }

    private RequestPostProcessor identity(
            UUID user,
            UUID tenant
    ) {

        return TestAuthentication.tenant(
                user,
                tenant,
                "TENANT_STAFF"
        );
    }

    private void insertTenant(UUID tenant) {

        jdbc.update("""
                        INSERT INTO tenants (
                            id,
                            name,
                            slug
                        )
                        VALUES (?, ?, ?)
                        """,
                tenant,
                "Tenant Isolation",
                "isolation-" + tenant
        );
    }

    private void insertUser(UUID user) {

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
                "isolation-" + user + "@example.test",
                "test-only",
                "Isolation User"
        );
    }

    private void grantRead(
            UUID tenant,
            UUID user
    ) {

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
                        VALUES (
                            ?, ?,
                            'tenant.bookings.read',
                            'ALLOW'
                        )
                        """,
                user,
                tenant
        );
    }

    private UUID insertBooking(UUID tenant) {

        UUID customer = UUID.randomUUID();
        UUID professional = UUID.randomUUID();
        UUID service = UUID.randomUUID();
        UUID category = UUID.randomUUID();
        UUID bookingId = UUID.randomUUID();

        Instant now = Instant.now();

        Timestamp timestamp = Timestamp.from(now);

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
                "Cliente Isolation",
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
                "Categoria",
                timestamp,
                timestamp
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
                "Massagem",
                60,
                new BigDecimal("150.00"),
                "ACTIVE",
                timestamp,
                timestamp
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
                "Profissional",
                timestamp,
                timestamp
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
                timestamp
        );

        Instant start = now.plusSeconds(7 * 86400L);

        bookings.save(
                new Booking(
                        bookingId,
                        tenant,
                        customer,
                        professional,
                        service,
                        start,
                        start.plusSeconds(3600),
                        start,
                        start.plusSeconds(3600),
                        BookingStatus.PENDING_CONFIRMATION,
                        "Massagem",
                        60,
                        0,
                        0,
                        new BigDecimal("150.00"),
                        null,
                        now.plusSeconds(1800),
                        now,
                        now
                )
        );

        return bookingId;
    }

    private String statusOf(UUID bookingId) {

        return jdbc.queryForObject("""
                        SELECT status
                        FROM appointments
                        WHERE id = ?
                        """,
                String.class,
                bookingId
        );
    }

    private int historyCount(UUID tenant) {

        Integer count = jdbc.queryForObject("""
                        SELECT (
                            SELECT COUNT(*)
                            FROM appointment_status_history
                            WHERE tenant_id = ?
                        ) + (
                            SELECT COUNT(*)
                            FROM appointment_reschedule_history
                            WHERE tenant_id = ?
                        )
                        """,
                Integer.class,
                tenant,
                tenant
        );

        return count == null ? 0 : count;
    }
}
