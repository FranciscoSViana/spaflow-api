package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.port.out.BookingHistoryRepositoryPort;
import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.domain.model.BookingStatus;
import com.spaflow.booking.domain.model.BookingStatusHistory;
import com.spaflow.shared.support.TestJwtKeys;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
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
class ExpirePendingBookingsIntegrationTest {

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
    private ExpirePendingBookingsUseCase useCase;
    @Autowired
    private BookingRepositoryPort bookingRepository;
    @Autowired
    private BookingHistoryRepositoryPort historyRepository;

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
        start = Instant.now().plus(7, ChronoUnit.DAYS)
                .truncatedTo(ChronoUnit.HOURS);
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

    @Test
    void shouldExpirePendingBookingAndPersistHistory() {
        insertBooking(tenantId, bookingId, customerId, professionalId, serviceId,
                start, "PENDING_CONFIRMATION", Instant.now().minusSeconds(60));

        assertEquals(1, useCase.execute(100));
        assertEquals(BookingStatus.EXPIRED,
                bookingRepository.findById(tenantId, bookingId).orElseThrow().status());

        List<BookingStatusHistory> histories = historyRepository.findByBookingId(tenantId, bookingId);
        assertEquals(1, histories.size());
        BookingStatusHistory history = histories.getFirst();
        assertAll(
                () -> assertEquals(tenantId, history.tenantId()),
                () -> assertEquals(bookingId, history.bookingId()),
                () -> assertEquals(BookingStatus.PENDING_CONFIRMATION, history.previousStatus()),
                () -> assertEquals(BookingStatus.EXPIRED, history.newStatus()),
                () -> assertNull(history.changedBy()),
                () -> assertEquals("Prazo de confirmação expirado automaticamente.", history.reason())
        );
    }

    @Test
    void shouldBeIdempotent() {
        insertBooking(tenantId, bookingId, customerId, professionalId, serviceId,
                start, "PENDING_CONFIRMATION", Instant.now().minusSeconds(60));

        assertEquals(1, useCase.execute(100));
        assertEquals(0, useCase.execute(100));
        assertEquals(1, historyRepository.findByBookingId(tenantId, bookingId).size());
    }

    @Test
    void shouldNotExpireFutureOrConfirmedBookings() {
        insertBooking(tenantId, bookingId, customerId, professionalId, serviceId,
                start, "PENDING_CONFIRMATION", Instant.now().plusSeconds(3600));
        UUID confirmedId = UUID.randomUUID();
        insertBooking(tenantId, confirmedId, customerId, professionalId, serviceId,
                start.plus(3, ChronoUnit.HOURS), "CONFIRMED", Instant.now().minusSeconds(60));

        assertEquals(0, useCase.execute(100));
        assertEquals(BookingStatus.PENDING_CONFIRMATION,
                bookingRepository.findById(tenantId, bookingId).orElseThrow().status());
        assertEquals(BookingStatus.CONFIRMED,
                bookingRepository.findById(tenantId, confirmedId).orElseThrow().status());
        assertTrue(historyRepository.findByBookingId(tenantId, bookingId).isEmpty());
        assertTrue(historyRepository.findByBookingId(tenantId, confirmedId).isEmpty());
    }

    @Test
    void shouldRollbackStatusWhenRealHistoryInsertFails() {
        insertBooking(tenantId, bookingId, customerId, professionalId, serviceId,
                start, "PENDING_CONFIRMATION", Instant.now().minusSeconds(60));
        // Constraint temporária, no mesmo padrão do RescheduleBookingIntegrationTest.
        jdbc.execute("""
                ALTER TABLE appointment_status_history
                ADD CONSTRAINT ck_test_expiration_history_failure
                CHECK (reason <> 'Prazo de confirmação expirado automaticamente.')
                """);
        try {
            assertThrows(DataIntegrityViolationException.class, () -> useCase.execute(100));
            assertEquals(BookingStatus.PENDING_CONFIRMATION,
                    bookingRepository.findById(tenantId, bookingId).orElseThrow().status());
            assertTrue(historyRepository.findByBookingId(tenantId, bookingId).isEmpty());
        } finally {
            jdbc.execute("""
                    ALTER TABLE appointment_status_history
                    DROP CONSTRAINT IF EXISTS ck_test_expiration_history_failure
                    """);
        }
    }

    @Test
    void shouldProcessDifferentTenantsWithoutMixingHistory() {
        UUID secondTenant = UUID.randomUUID();
        UUID secondCustomer = UUID.randomUUID();
        UUID secondService = UUID.randomUUID();
        UUID secondProfessional = UUID.randomUUID();
        UUID secondBooking = UUID.randomUUID();
        insertTenantFixtures(secondTenant, secondCustomer, secondService, secondProfessional);
        Instant due = Instant.now().minusSeconds(60);
        insertBooking(tenantId, bookingId, customerId, professionalId, serviceId,
                start, "PENDING_CONFIRMATION", due);
        insertBooking(secondTenant, secondBooking, secondCustomer, secondProfessional,
                secondService, start, "PENDING_CONFIRMATION", due);

        assertEquals(2, useCase.execute(100));
        assertEquals(BookingStatus.EXPIRED,
                bookingRepository.findById(tenantId, bookingId).orElseThrow().status());
        assertEquals(BookingStatus.EXPIRED,
                bookingRepository.findById(secondTenant, secondBooking).orElseThrow().status());
        assertEquals(tenantId,
                historyRepository.findByBookingId(tenantId, bookingId).getFirst().tenantId());
        assertEquals(secondTenant,
                historyRepository.findByBookingId(secondTenant, secondBooking).getFirst().tenantId());
        assertTrue(historyRepository.findByBookingId(tenantId, secondBooking).isEmpty());
    }

    @Test
    void shouldExpireOnlyOnceWhenTwoWorkersCompete() throws Exception {
        insertBooking(tenantId, bookingId, customerId, professionalId, serviceId,
                start, "PENDING_CONFIRMATION", Instant.now().minusSeconds(60));
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch release = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            java.util.concurrent.Callable<Integer> task = () -> {
                ready.countDown();
                if (!release.await(10, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("Timeout sincronizando workers");
                }
                return useCase.execute(100);
            };
            Future<Integer> first = executor.submit(task);
            Future<Integer> second = executor.submit(task);
            try {
                assertTrue(ready.await(10, TimeUnit.SECONDS));
            } finally {
                release.countDown();
            }
            assertEquals(1, first.get(20, TimeUnit.SECONDS) + second.get(20, TimeUnit.SECONDS));
        } finally {
            release.countDown();
        }
        assertEquals(BookingStatus.EXPIRED,
                bookingRepository.findById(tenantId, bookingId).orElseThrow().status());
        assertEquals(1, historyRepository.findByBookingId(tenantId, bookingId).size());
    }

    @Test
    void shouldReleaseOccupiedIntervalAfterExpiration() {
        insertBooking(tenantId, bookingId, customerId, professionalId, serviceId,
                start, "PENDING_CONFIRMATION", Instant.now().minusSeconds(60));
        assertEquals(1, useCase.execute(100));

        UUID replacementId = UUID.randomUUID();
        assertDoesNotThrow(() -> insertBooking(
                tenantId, replacementId, customerId, professionalId, serviceId,
                start, "PENDING_CONFIRMATION", Instant.now().plusSeconds(1800)));
        assertEquals(BookingStatus.PENDING_CONFIRMATION,
                bookingRepository.findById(tenantId, replacementId).orElseThrow().status());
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
