package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.port.out.BookingHistoryRepositoryPort;
import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.domain.exception.BookingConflictException;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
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
class ConfirmBookingExpirationConcurrencyIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17");

    @DynamicPropertySource
    static void configureDatabase(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);

        TestJwtKeys.register(registry);
    }

    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ConfirmBookingUseCase confirmBooking;
    @Autowired
    private ExpireProfessionalPendingBookingsUseCase expirePending;
    @Autowired
    private BookingRepositoryPort bookingRepository;
    @Autowired
    private BookingHistoryRepositoryPort historyRepository;
    @Autowired
    private PlatformTransactionManager transactionManager;

    private final List<UUID> tenantsToClean = new ArrayList<>();
    private UUID tenantId;
    private UUID customerId;
    private UUID serviceId;
    private UUID professionalId;
    private UUID bookingId;
    private Instant start;

    @BeforeEach
    void setUp() {
        tenantId = UUID.randomUUID();
        customerId = UUID.randomUUID();
        serviceId = UUID.randomUUID();
        professionalId = UUID.randomUUID();
        bookingId = UUID.randomUUID();
        start = Instant.now().plus(7, ChronoUnit.DAYS).truncatedTo(ChronoUnit.HOURS);
        insertTenantFixtures(tenantId, customerId, serviceId, professionalId);
    }

    @AfterEach
    void cleanUp() {
        for (UUID id : tenantsToClean) {
            jdbc.update("DELETE FROM appointment_status_history WHERE tenant_id = ?", id);
            jdbc.update("DELETE FROM appointment_reschedule_history WHERE tenant_id = ?", id);
            jdbc.update("DELETE FROM appointments WHERE tenant_id = ?", id);
            jdbc.update("DELETE FROM professionals WHERE tenant_id = ?", id);
            jdbc.update("DELETE FROM spa_services WHERE tenant_id = ?", id);
            jdbc.update("DELETE FROM service_categories WHERE tenant_id = ?", id);
            jdbc.update("DELETE FROM customers WHERE tenant_id = ?", id);
            jdbc.update("DELETE FROM tenants WHERE id = ?", id);
        }
        tenantsToClean.clear();
    }

    private int expire() {
        Integer count = new TransactionTemplate(transactionManager).execute(
                status -> expirePending.execute(tenantId, professionalId,
                        start, start.plus(75, ChronoUnit.MINUTES)));
        return java.util.Objects.requireNonNull(count);
    }

    @Test
    void shouldRejectConfirmationAfterDeadlineAndExpireOnce() {
        insertBooking(tenantId, bookingId, customerId, professionalId, serviceId,
                start, "PENDING_CONFIRMATION", Instant.now().minusSeconds(120));

        assertThrows(BookingConflictException.class,
                () -> confirmBooking.execute(tenantId, bookingId, UUID.randomUUID()));
        assertEquals(1, expire());
        assertEquals(0, expire());
        assertEquals(BookingStatus.EXPIRED,
                bookingRepository.findById(tenantId, bookingId).orElseThrow().status());
        assertEquals(1, historyRepository.findByBookingId(tenantId, bookingId).size());
    }

    @Test
    void shouldConfirmValidPendingAndPreventExpiration() {
        insertBooking(tenantId, bookingId, customerId, professionalId, serviceId,
                start, "PENDING_CONFIRMATION", Instant.now().plusSeconds(3600));

        assertEquals(BookingStatus.CONFIRMED,
                confirmBooking.execute(tenantId, bookingId, UUID.randomUUID()).status());
        assertEquals(0, expire());
        assertEquals(BookingStatus.CONFIRMED,
                bookingRepository.findById(tenantId, bookingId).orElseThrow().status());
        assertEquals(1, historyRepository.findByBookingId(tenantId, bookingId).size());
    }

    @Test
    void shouldRemainExpiredWhenConfirmationAndExpirationRaceAfterDeadline() throws Exception {
        insertBooking(tenantId, bookingId, customerId, professionalId, serviceId,
                start, "PENDING_CONFIRMATION", Instant.now().minusSeconds(120));

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch release = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<Boolean> confirmation = executor.submit(() -> {
                ready.countDown();
                if (!release.await(10, TimeUnit.SECONDS))
                    throw new IllegalStateException("Timeout aguardando início da confirmação");
                try {
                    confirmBooking.execute(tenantId, bookingId, UUID.randomUUID());
                    return true;
                } catch (BookingConflictException exception) {
                    return false;
                }
            });
            Future<Integer> expiration = executor.submit(() -> {
                ready.countDown();
                if (!release.await(10, TimeUnit.SECONDS))
                    throw new IllegalStateException("Timeout aguardando início da expiração");
                return expire();
            });
            try {
                assertTrue(ready.await(10, TimeUnit.SECONDS));
            } finally {
                release.countDown();
            }
            assertFalse(confirmation.get(20, TimeUnit.SECONDS));
            assertEquals(1, expiration.get(20, TimeUnit.SECONDS));
        } finally {
            release.countDown();
        }

        assertEquals(BookingStatus.EXPIRED,
                bookingRepository.findById(tenantId, bookingId).orElseThrow().status());
        var histories = historyRepository.findByBookingId(tenantId, bookingId);
        assertEquals(1, histories.size());
        assertEquals(BookingStatus.EXPIRED, histories.getFirst().newStatus());
    }

    private void insertTenantFixtures(
            UUID tenant, UUID customer, UUID service, UUID professional) {
        UUID category = UUID.randomUUID();
        Instant now = Instant.now();
        tenantsToClean.add(tenant);
        jdbc.update("INSERT INTO tenants (id, name, slug) VALUES (?, ?, ?)",
                tenant, "SpaFlow Expiration Test", "expiration-" + tenant);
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
                        """, service, tenant, category, "Massagem Relaxante", 75,
                new BigDecimal("150.00"), "ACTIVE", Timestamp.from(now), Timestamp.from(now));
        jdbc.update("""
                        INSERT INTO professionals (id, tenant_id, full_name, status, created_at, updated_at)
                        VALUES (?, ?, ?, ?, ?, ?)
                        """, professional, tenant, "Profissional Teste", "ACTIVE",
                Timestamp.from(now), Timestamp.from(now));
    }

    private void insertBooking(
            UUID tenant, UUID booking, UUID customer, UUID professional, UUID service,
            Instant appointmentStart, String status, Instant expiresAt) {
        Instant now = Instant.now();
        Instant end = appointmentStart.plus(75, ChronoUnit.MINUTES);
        jdbc.update("""
                        INSERT INTO appointments (
                            id, tenant_id, customer_id, professional_id, service_id,
                            start_at, end_at, occupied_start_at, occupied_end_at,
                            status, service_name_snapshot, duration_minutes_snapshot,
                            buffer_before_minutes_snapshot, buffer_after_minutes_snapshot,
                            price_snapshot, expires_at, created_at, updated_at
                        ) VALUES (
                            ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?
                        )
                        """, booking, tenant, customer, professional, service,
                Timestamp.from(appointmentStart), Timestamp.from(end),
                Timestamp.from(appointmentStart), Timestamp.from(end),
                status, "Massagem Relaxante", 75, 0, 0, new BigDecimal("150.00"),
                Timestamp.from(expiresAt), Timestamp.from(now), Timestamp.from(now));
    }
}
