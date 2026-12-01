package com.spaflow.booking.adapter.in.web;

import com.spaflow.booking.application.usecase.FindBookingsUseCase;
import com.spaflow.booking.domain.exception.BookingNotFoundException;
import com.spaflow.shared.support.TestJwtKeys;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Testa a cadeia HTTP e a autorização REAL (TenantPermissionGuard + banco).
 * Somente FindBookingsUseCase é simulado, para isolar o teste de autorização
 * da persistência de agendamentos, coberta por testes próprios.
 * jwt() do Spring Security Test injeta autenticação de teste: NÃO testa
 * assinatura, expiração ou decodificação criptográfica do Bearer token.
 */
@SpringBootTest(properties = "spaflow.booking.expiration.enabled=false")
@AutoConfigureMockMvc
@Testcontainers
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.AFTER_CLASS
)
class BookingTenantSecurityIntegrationTest {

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
    @MockitoBean
    FindBookingsUseCase findBookings;

    private UUID spaA, spaB, reader, noPermission, outsider, bookingId;

    @BeforeEach
    void setUp() {
        spaA = UUID.randomUUID();
        spaB = UUID.randomUUID();
        reader = UUID.randomUUID();
        noPermission = UUID.randomUUID();
        outsider = UUID.randomUUID();
        bookingId = UUID.randomUUID();
        insertTenant(spaA);
        insertTenant(spaB);
        insertUser(reader);
        insertUser(noPermission);
        insertUser(outsider);
        membership(spaA, reader);
        membership(spaA, noPermission);
        // A permissão é concedida somente ao leitor, no spa A.
        jdbc.update("""
                INSERT INTO access_user_overrides
                  (user_id, tenant_id, permission_code, effect)
                VALUES (?, ?, 'tenant.bookings.read', 'ALLOW')
                """, reader, spaA);
    }

    @AfterEach
    void cleanUp() {
        if (spaA == null) return;
        for (UUID tenant : List.of(spaA, spaB)) {
            jdbc.update("DELETE FROM access_user_overrides WHERE tenant_id = ?", tenant);
            jdbc.update("DELETE FROM tenant_memberships WHERE tenant_id = ?", tenant);
            jdbc.update("DELETE FROM tenants WHERE id = ?", tenant);
        }
        for (UUID user : List.of(reader, noPermission, outsider)) {
            jdbc.update("DELETE FROM users WHERE id = ?", user);
        }
        clearInvocations(findBookings);
    }

    @Test
    void unauthenticatedRequestReturns401() throws Exception {
        mvc.perform(get("/api/v1/bookings"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(findBookings);
    }

    @Test
    void authenticatedUserWithoutPermissionReturns403() throws Exception {
        mvc.perform(get("/api/v1/bookings").with(identity(noPermission, spaA)))
                .andExpect(status().isForbidden());
        verifyNoInteractions(findBookings);
    }

    @Test
    void userWithoutTenantMembershipReturns403() throws Exception {
        mvc.perform(get("/api/v1/bookings").with(identity(outsider, spaA)))
                .andExpect(status().isForbidden());
        verifyNoInteractions(findBookings);
    }

    @Test
    void readerCannotSwitchToAnotherTenantByChangingJwtClaim() throws Exception {
        // jwt() injeta o principal: verifica autorização no banco, NÃO falsificação real de JWT.
        mvc.perform(get("/api/v1/bookings").with(identity(reader, spaB)))
                .andExpect(status().isForbidden());
        verifyNoInteractions(findBookings);
    }

    @Test
    void authorizedReaderCanListBookingsOfItsOwnTenant() throws Exception {
        when(findBookings.execute(eq(spaA), isNull(), isNull(), isNull(), isNull(), isNull()))
                .thenReturn(List.of());

        mvc.perform(get("/api/v1/bookings").with(identity(reader, spaA)))
                .andExpect(status().isOk());

        verify(findBookings).execute(eq(spaA), isNull(), isNull(), isNull(), isNull(), isNull());
    }

    @Test
    void authorizedReaderGets404ForBookingAbsentFromItsTenant() throws Exception {
        when(findBookings.findById(spaA, bookingId))
                .thenThrow(new BookingNotFoundException());

        mvc.perform(get("/api/v1/bookings/{id}", bookingId)
                        .with(identity(reader, spaA)))
                .andExpect(status().isNotFound());

        verify(findBookings).findById(spaA, bookingId);
    }

    @Test
    void readOnlyUserCannotRescheduleBooking() throws Exception {
        mvc.perform(patch("/api/v1/bookings/{id}/reschedule", bookingId)
                        .with(identity(reader, spaA))
                        .contentType("application/json")
                        .content("{\"start\":\"2030-01-01T15:00:00Z\"}"))
                .andExpect(status().isForbidden());
    }

    private org.springframework.test.web.servlet.request.RequestPostProcessor identity(
            UUID userId, UUID tenantId) {
        return jwt().jwt(token -> token
                .subject(userId.toString())
                .claim("tenant_id", tenantId.toString()));
    }

    private void insertTenant(UUID id) {
        jdbc.update("INSERT INTO tenants (id, name, slug) VALUES (?, ?, ?)",
                id, "Spa Security Test", "security-" + id);
    }

    private void insertUser(UUID id) {
        jdbc.update("""
                INSERT INTO users (id, email, password_hash, full_name, status)
                VALUES (?, ?, ?, ?, 'ACTIVE')
                """, id, "security-" + id + "@example.test", "not-a-real-hash", "Security Test User");
    }

    private void membership(UUID tenantId, UUID userId) {
        jdbc.update("""
                INSERT INTO tenant_memberships (tenant_id, user_id, role, status)
                VALUES (?, ?, 'TENANT_STAFF', 'ACTIVE')
                """, tenantId, userId);
    }
}
