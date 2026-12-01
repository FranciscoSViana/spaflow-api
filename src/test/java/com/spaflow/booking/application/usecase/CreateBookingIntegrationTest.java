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
class CreateBookingIntegrationTest {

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
    private CreateBookingUseCase createBooking;
    @Autowired
    private BookingRepositoryPort bookingRepository;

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

    @Test
    void shouldCreatePendingBookingAndHistory() {
        Booking created = createBooking.execute(
                tenantId, customerId, professionalId, serviceId,
                requestedStart, "Agendamento de teste", null);

        assertEquals(BookingStatus.PENDING_CONFIRMATION, created.status());
        assertEquals(requestedStart, created.start());
        assertEquals(requestedStart.plusSeconds(3600), created.end());
        assertEquals(1, count("appointments", tenantId));
        assertEquals(1, count("appointment_status_history", tenantId));
        assertTrue(bookingRepository.findById(tenantId, created.id()).isPresent());
    }

    @Test
    void shouldRejectOccupiedSlotWithoutWritingAnotherHistory() {
        createBooking.execute(tenantId, customerId, professionalId, serviceId,
                requestedStart, null, null);

        assertThrows(BookingConflictException.class, () -> createBooking.execute(
                tenantId, customerId, professionalId, serviceId,
                requestedStart, null, null));

        assertEquals(1, count("appointments", tenantId));
        assertEquals(1, count("appointment_status_history", tenantId));
    }

    @Test
    void shouldExpireDuePendingBookingAndReuseItsSlot() {
        Instant now = Instant.now();
        Booking expiredPending = new Booking(
                UUID.randomUUID(), tenantId, customerId, professionalId, serviceId,
                requestedStart, requestedStart.plusSeconds(3600),
                requestedStart, requestedStart.plusSeconds(3600),
                BookingStatus.PENDING_CONFIRMATION, "Massagem Relaxante",
                60, 0, 0, new BigDecimal("150.00"), null,
                now.minusSeconds(60), now.minusSeconds(3600), now.minusSeconds(3600));
        bookingRepository.save(expiredPending);

        Booking created = createBooking.execute(tenantId, customerId, professionalId,
                serviceId, requestedStart, null, null);

        assertEquals(BookingStatus.PENDING_CONFIRMATION, created.status());
        assertEquals("EXPIRED", statusOf(expiredPending.id()));
        assertEquals(2, count("appointments", tenantId));
        assertEquals(1, jdbc.queryForObject("""
                SELECT COUNT(*) FROM appointments
                WHERE tenant_id = ? AND professional_id = ?
                  AND status IN ('PENDING_CONFIRMATION', 'CONFIRMED')
                """, Integer.class, tenantId, professionalId));
    }

    @Test
    void concurrentCreateRequestsMustProduceExactlyOneBooking() throws Exception {
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch release = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Callable<Boolean> task = () -> {
                ready.countDown();
                if (!release.await(10, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("Timeout aguardando inicio simultaneo");
                }
                try {
                    createBooking.execute(tenantId, customerId, professionalId,
                            serviceId, requestedStart, null, null);
                    return true;
                } catch (BookingConflictException expected) {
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
            assertEquals(1, successes);
        } finally {
            release.countDown();
        }
        assertEquals(1, count("appointments", tenantId));
        assertEquals(1, count("appointment_status_history", tenantId));
    }

    private String statusOf(UUID bookingId) {
        return jdbc.queryForObject("""
                SELECT status FROM appointments WHERE tenant_id = ? AND id = ?
                """, String.class, tenantId, bookingId);
    }

    private int count(String table, UUID tenant) {
        // Table names are fixed, internal test constants (never user input).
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
