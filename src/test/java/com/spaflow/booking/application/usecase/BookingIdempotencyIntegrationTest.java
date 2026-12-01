package com.spaflow.booking.application.usecase;

import com.spaflow.booking.domain.exception.BookingConflictException;
import com.spaflow.shared.support.TestJwtKeys;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.sql.Time;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
@SpringBootTest(properties = "spaflow.booking.expiration.enabled=false")
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.AFTER_CLASS
)
class BookingIdempotencyIntegrationTest {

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
    private JdbcTemplate jdbc;
    @Autowired
    private CreateIdempotentBookingUseCase idempotentBooking;

    private final List<UUID> tenants = new ArrayList<>();
    private UUID tenantId;
    private UUID customerId;
    private UUID professionalId;
    private UUID serviceId;
    private Instant requestedStart;

    @BeforeEach
    void setUp() {
        tenantId = UUID.randomUUID();
        customerId = UUID.randomUUID();
        professionalId = UUID.randomUUID();
        serviceId = UUID.randomUUID();
        LocalDate date = LocalDate.now(ZoneId.of("America/Sao_Paulo")).plusDays(7);
        requestedStart = date.atTime(14, 0).atZone(ZoneId.of("America/Sao_Paulo")).toInstant();
        insertFixtures(tenantId, customerId, professionalId, serviceId, date);
    }

    @AfterEach
    void cleanUp() {
        for (UUID tenant : tenants) {
            jdbc.update("DELETE FROM booking_idempotency WHERE tenant_id = ?", tenant);
            jdbc.update("DELETE FROM appointment_status_history WHERE tenant_id = ?", tenant);
            jdbc.update("DELETE FROM appointment_reschedule_history WHERE tenant_id = ?", tenant);
            jdbc.update("DELETE FROM appointments WHERE tenant_id = ?", tenant);
            jdbc.update("DELETE FROM availability_blocks WHERE tenant_id = ?", tenant);
            jdbc.update("DELETE FROM availability_weekly_hours WHERE tenant_id = ?", tenant);
            jdbc.update("DELETE FROM professional_services WHERE tenant_id = ?", tenant);
            jdbc.update("DELETE FROM professionals WHERE tenant_id = ?", tenant);
            jdbc.update("DELETE FROM spa_services WHERE tenant_id = ?", tenant);
            jdbc.update("DELETE FROM service_categories WHERE tenant_id = ?", tenant);
            jdbc.update("DELETE FROM customers WHERE tenant_id = ?", tenant);
            jdbc.update("DELETE FROM tenant_settings WHERE tenant_id = ?", tenant);
            jdbc.update("DELETE FROM tenants WHERE id = ?", tenant);
        }
        tenants.clear();
    }

    private CreateIdempotentBookingUseCase.Result create(UUID tenant, String key, Instant start, String message) {
        return idempotentBooking.execute(tenant, key, customerId, professionalId,
                serviceId, start, message, null);
    }

    @Test
    void firstRequestMustCreateBookingAndHistory() {
        var result = create(tenantId, "first", requestedStart, "Teste");
        assertFalse(result.replayed());
        assertEquals(1, count("appointments", tenantId));
        assertEquals(1, count("appointment_status_history", tenantId));
        assertEquals(1, count("booking_idempotency", tenantId));
        assertEquals(result.booking().id(), linkedBooking(tenantId, "first"));
    }

    @Test
    void sameKeyAndPayloadMustReplayWithoutCreatingHistory() {
        var first = create(tenantId, "repeat", requestedStart, "Teste");
        var second = create(tenantId, "repeat", requestedStart, "Teste");
        assertFalse(first.replayed());
        assertTrue(second.replayed());
        assertEquals(first.booking().id(), second.booking().id());
        assertEquals(1, count("appointments", tenantId));
        assertEquals(1, count("appointment_status_history", tenantId));
    }

    @Test
    void sameKeyWithDifferentPayloadMustConflict() {
        create(tenantId, "different", requestedStart, "Mensagem A");
        assertThrows(BookingConflictException.class,
                () -> create(tenantId, "different", requestedStart, "Mensagem B"));
        assertEquals(1, count("appointments", tenantId));
        assertEquals(1, count("appointment_status_history", tenantId));
    }

    @Test
    void invalidBookingMustRollbackIdempotencyClaim() {
        Instant past = Instant.now().minusSeconds(3600);
        assertThrows(IllegalArgumentException.class,
                () -> create(tenantId, "invalid", past, null));
        assertEquals(0, count("booking_idempotency", tenantId));
        assertEquals(0, count("appointments", tenantId));
        assertEquals(0, count("appointment_status_history", tenantId));
    }

    @Test
    void sameKeyAcrossTenantsMustBeIndependent() {
        UUID secondTenant = UUID.randomUUID();
        LocalDate date = requestedStart.atZone(ZoneId.of("America/Sao_Paulo")).toLocalDate();
        UUID secondCustomer = UUID.randomUUID();
        UUID secondProfessional = UUID.randomUUID();
        UUID secondService = UUID.randomUUID();
        insertFixtures(secondTenant, secondCustomer, secondProfessional, secondService, date);
        var first = create(tenantId, "shared", requestedStart, null);
        var second = idempotentBooking.execute(secondTenant, "shared", secondCustomer,
                secondProfessional, secondService, requestedStart, null, null);
        assertFalse(first.replayed());
        assertFalse(second.replayed());
        assertNotEquals(first.booking().id(), second.booking().id());
        assertEquals(1, count("appointments", tenantId));
        assertEquals(1, count("appointments", secondTenant));
    }

    @Test
    void simultaneousRequestsWithSameKeyMustCreateOnlyOnce() throws Exception {
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch release = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Callable<CreateIdempotentBookingUseCase.Result> task = () -> {
                ready.countDown();
                if (!release.await(10, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("Timeout aguardando inicio simultaneo");
                }
                return create(tenantId, "concurrent", requestedStart, null);
            };
            Future<CreateIdempotentBookingUseCase.Result> first = executor.submit(task);
            Future<CreateIdempotentBookingUseCase.Result> second = executor.submit(task);
            try {
                assertTrue(ready.await(10, TimeUnit.SECONDS));
            } finally {
                release.countDown();
            }
            var a = first.get(45, TimeUnit.SECONDS);
            var b = second.get(45, TimeUnit.SECONDS);
            assertEquals(a.booking().id(), b.booking().id());
            assertNotEquals(a.replayed(), b.replayed());
        } finally {
            release.countDown();
        }
        assertEquals(1, count("appointments", tenantId));
        assertEquals(1, count("appointment_status_history", tenantId));
        assertEquals(1, count("booking_idempotency", tenantId));
    }

    private UUID linkedBooking(UUID tenant, String key) {
        return jdbc.queryForObject("""
                SELECT booking_id FROM booking_idempotency
                WHERE tenant_id = ? AND idempotency_key = ?
                """, UUID.class, tenant, key);
    }

    private int count(String table, UUID tenant) {
        // Somente constantes internas definidas nos testes.
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE tenant_id = ?",
                Integer.class, tenant);
    }

    private void insertFixtures(UUID tenant, UUID customer, UUID professional,
                                UUID service, LocalDate date) {
        tenants.add(tenant);
        UUID category = UUID.randomUUID();
        Timestamp now = Timestamp.from(Instant.now());
        jdbc.update("INSERT INTO tenants (id, name, slug) VALUES (?, ?, ?)",
                tenant, "SpaFlow Create Integration", "create-integration-" + tenant);
        jdbc.update("INSERT INTO customers (id, tenant_id, full_name, phone) VALUES (?, ?, ?, ?)",
                customer, tenant, "Cliente Teste", "119" + customer.toString().replace("-", "").substring(0, 8));
        jdbc.update("""
                INSERT INTO service_categories(id,tenant_id,name,active,created_at,updated_at)
                VALUES (?,?,?,TRUE,?,?)
                """, category, tenant, "Massagens", now, now);
        jdbc.update("""
                        INSERT INTO spa_services(id,tenant_id,category_id,name,duration_minutes,price,status,created_at,updated_at)
                        VALUES (?,?,?,?,?,?,?,?,?)
                        """, service, tenant, category, "Massagem Relaxante", 60,
                new BigDecimal("150.00"), "ACTIVE", now, now);
        jdbc.update("""
                INSERT INTO professionals(id,tenant_id,full_name,status,created_at,updated_at)
                VALUES (?,?,?,'ACTIVE',?,?)
                """, professional, tenant, "Profissional Teste", now, now);
        jdbc.update("""
                INSERT INTO professional_services(tenant_id,professional_id,service_id,created_at)
                VALUES (?,?,?,?)
                """, tenant, professional, service, now);
        for (UUID owner : new UUID[]{null, professional}) {
            jdbc.update("""
                            INSERT INTO availability_weekly_hours
                              (id,tenant_id,professional_id,day_of_week,start_time,end_time)
                            VALUES (?,?,?,?,?,?)
                            """, UUID.randomUUID(), tenant, owner, date.getDayOfWeek().getValue(),
                    Time.valueOf("08:00:00"), Time.valueOf("20:00:00"));
        }
    }
}
