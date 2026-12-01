package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.domain.exception.BookingConflictException;
import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.domain.model.BookingStatus;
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
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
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
class BookingDoubleBookingIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17");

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
    private JdbcTemplate jdbc;
    @Autowired
    private BookingRepositoryPort repository;

    private final List<UUID> tenants = new ArrayList<>();
    private UUID tenantId;
    private UUID customerId;
    private UUID professionalId;
    private UUID serviceId;
    private Instant start;

    @BeforeEach
    void setUp() {
        tenantId = UUID.randomUUID();
        customerId = UUID.randomUUID();
        professionalId = UUID.randomUUID();
        serviceId = UUID.randomUUID();
        start = Instant.now().plus(7, ChronoUnit.DAYS).truncatedTo(ChronoUnit.HOURS);
        insertFixtures(tenantId, customerId, professionalId, serviceId);
    }

    @AfterEach
    void cleanUp() {
        for (UUID tenant : tenants) {
            jdbc.update("DELETE FROM appointment_status_history WHERE tenant_id = ?", tenant);
            jdbc.update("DELETE FROM appointment_reschedule_history WHERE tenant_id = ?", tenant);
            jdbc.update("DELETE FROM appointments WHERE tenant_id = ?", tenant);
            jdbc.update("DELETE FROM professionals WHERE tenant_id = ?", tenant);
            jdbc.update("DELETE FROM spa_services WHERE tenant_id = ?", tenant);
            jdbc.update("DELETE FROM service_categories WHERE tenant_id = ?", tenant);
            jdbc.update("DELETE FROM customers WHERE tenant_id = ?", tenant);
            jdbc.update("DELETE FROM tenants WHERE id = ?", tenant);
        }
        tenants.clear();
    }

    @Test
    void concurrentInsertsMustHaveExactlyOneWinner() throws Exception {
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch release = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Callable<Boolean> task = () -> {
                ready.countDown();
                if (!release.await(10, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("Timeout aguardando inicio simultaneo");
                }
                try {
                    repository.save(booking(tenantId, customerId, professionalId, serviceId,
                            start, 60, BookingStatus.PENDING_CONFIRMATION));
                    return true;
                } catch (BookingConflictException conflict) {
                    return false;
                }
            };
            Future<Boolean> first = executor.submit(task);
            Future<Boolean> second = executor.submit(task);
            try {
                assertTrue(ready.await(10, TimeUnit.SECONDS));
            } finally {
                release.countDown();
            }
            int successes = (first.get(30, TimeUnit.SECONDS) ? 1 : 0)
                    + (second.get(30, TimeUnit.SECONDS) ? 1 : 0);
            assertEquals(1, successes, "Apenas uma insercao concorrente pode vencer");
        } finally {
            release.countDown();
        }
        assertEquals(1, countAppointments(tenantId));
    }

    @Test
    void overlappingIntervalsMustConflict() {
        repository.save(booking(tenantId, customerId, professionalId, serviceId,
                start, 60, BookingStatus.CONFIRMED));
        assertThrows(BookingConflictException.class, () -> repository.save(
                booking(tenantId, customerId, professionalId, serviceId,
                        start.plus(30, ChronoUnit.MINUTES), 60, BookingStatus.PENDING_CONFIRMATION)));
        assertEquals(1, countAppointments(tenantId));
    }

    @Test
    void adjacentIntervalsMustBeAllowed() {
        repository.save(booking(tenantId, customerId, professionalId, serviceId,
                start, 60, BookingStatus.CONFIRMED));
        assertDoesNotThrow(() -> repository.save(booking(tenantId, customerId, professionalId,
                serviceId, start.plus(60, ChronoUnit.MINUTES), 60, BookingStatus.PENDING_CONFIRMATION)));
        assertEquals(2, countAppointments(tenantId));
    }

    @Test
    void differentProfessionalsMayShareSameTime() {
        UUID otherProfessional = UUID.randomUUID();
        insertProfessional(tenantId, otherProfessional);
        repository.save(booking(tenantId, customerId, professionalId, serviceId,
                start, 60, BookingStatus.CONFIRMED));
        assertDoesNotThrow(() -> repository.save(booking(tenantId, customerId,
                otherProfessional, serviceId, start, 60, BookingStatus.PENDING_CONFIRMATION)));
        assertEquals(2, countAppointments(tenantId));
    }

    @Test
    void differentTenantsMayShareSameTime() {
        UUID otherTenant = UUID.randomUUID();
        UUID otherCustomer = UUID.randomUUID();
        UUID otherProfessional = UUID.randomUUID();
        UUID otherService = UUID.randomUUID();
        insertFixtures(otherTenant, otherCustomer, otherProfessional, otherService);
        repository.save(booking(tenantId, customerId, professionalId, serviceId,
                start, 60, BookingStatus.CONFIRMED));
        assertDoesNotThrow(() -> repository.save(booking(otherTenant, otherCustomer,
                otherProfessional, otherService, start, 60, BookingStatus.PENDING_CONFIRMATION)));
        assertEquals(1, countAppointments(tenantId));
        assertEquals(1, countAppointments(otherTenant));
    }

    @Test
    void expiredStatusMustReleaseOccupiedInterval() {
        repository.save(booking(tenantId, customerId, professionalId, serviceId,
                start, 60, BookingStatus.EXPIRED));
        assertDoesNotThrow(() -> repository.save(booking(tenantId, customerId,
                professionalId, serviceId, start, 60, BookingStatus.PENDING_CONFIRMATION)));
        assertEquals(2, countAppointments(tenantId));
    }

    private int countAppointments(UUID tenant) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM appointments WHERE tenant_id = ?", Integer.class, tenant);
        return count == null ? 0 : count;
    }

    private Booking booking(UUID tenant, UUID customer, UUID professional, UUID service,
                            Instant serviceStart, int durationMinutes, BookingStatus status) {
        Instant now = Instant.now();
        Instant end = serviceStart.plus(durationMinutes, ChronoUnit.MINUTES);
        return new Booking(UUID.randomUUID(), tenant, customer, professional, service,
                serviceStart, end, serviceStart, end, status, "Massagem Relaxante",
                durationMinutes, 0, 0, new BigDecimal("150.00"), null,
                now.plus(30, ChronoUnit.MINUTES), now, now);
    }

    private void insertFixtures(UUID tenant, UUID customer, UUID professional, UUID service) {
        UUID category = UUID.randomUUID();
        Instant now = Instant.now();
        tenants.add(tenant);
        jdbc.update("INSERT INTO tenants (id, name, slug) VALUES (?, ?, ?)",
                tenant, "SpaFlow Double Booking Test", "double-booking-" + tenant);
        jdbc.update("INSERT INTO customers (id, tenant_id, full_name, phone) VALUES (?, ?, ?, ?)",
                customer, tenant, "Cliente Teste", "119" + customer.toString().replace("-", "").substring(0, 8));
        jdbc.update("""
                INSERT INTO service_categories (id, tenant_id, name, active, created_at, updated_at)
                VALUES (?, ?, ?, TRUE, ?, ?)
                """, category, tenant, "Massagens", Timestamp.from(now), Timestamp.from(now));
        jdbc.update("""
                        INSERT INTO spa_services
                            (id, tenant_id, category_id, name, duration_minutes, price, status, created_at, updated_at)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """, service, tenant, category, "Massagem Relaxante", 60,
                new BigDecimal("150.00"), "ACTIVE", Timestamp.from(now), Timestamp.from(now));
        insertProfessional(tenant, professional);
    }

    private void insertProfessional(UUID tenant, UUID professional) {
        Instant now = Instant.now();
        jdbc.update("""
                        INSERT INTO professionals (id, tenant_id, full_name, status, created_at, updated_at)
                        VALUES (?, ?, ?, 'ACTIVE', ?, ?)
                        """, professional, tenant, "Profissional Teste",
                Timestamp.from(now), Timestamp.from(now));
    }
}
