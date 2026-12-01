package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.port.out.BookingHistoryRepositoryPort;
import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.domain.exception.BookingConflictException;
import com.spaflow.booking.domain.exception.BookingNotFoundException;
import com.spaflow.booking.domain.model.BookingStatus;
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
import java.util.UUID;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
@SpringBootTest(properties = "spaflow.booking.expiration.enabled=false")
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.AFTER_CLASS
)
class BookingFinalizationIntegrationTest {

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
    private BookingRepositoryPort repository;
    @Autowired
    private BookingHistoryRepositoryPort historyRepository;
    @Autowired
    private CompleteBookingUseCase complete;
    @Autowired
    private MarkBookingNoShowUseCase noShow;

    private UUID tenantId;
    private UUID customerId;
    private UUID professionalId;
    private UUID serviceId;
    private UUID bookingId;

    @BeforeEach
    void setUp() {
        tenantId = UUID.randomUUID();
        customerId = UUID.randomUUID();
        professionalId = UUID.randomUUID();
        serviceId = UUID.randomUUID();
        bookingId = UUID.randomUUID();
        insertFixtures();
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM appointment_status_history WHERE tenant_id = ?", tenantId);
        jdbc.update("DELETE FROM appointment_reschedule_history WHERE tenant_id = ?", tenantId);
        jdbc.update("DELETE FROM appointments WHERE tenant_id = ?", tenantId);
        jdbc.update("DELETE FROM professionals WHERE tenant_id = ?", tenantId);
        jdbc.update("DELETE FROM spa_services WHERE tenant_id = ?", tenantId);
        jdbc.update("DELETE FROM service_categories WHERE tenant_id = ?", tenantId);
        jdbc.update("DELETE FROM customers WHERE tenant_id = ?", tenantId);
        jdbc.update("DELETE FROM tenants WHERE id = ?", tenantId);
    }

    @Test
    void shouldRejectCompletionBeforeEnd() {
        insertBooking(Instant.now().plus(2, ChronoUnit.HOURS));
        assertThrows(BookingConflictException.class,
                () -> complete.execute(tenantId, bookingId, null));
        assertStatusAndHistory(BookingStatus.CONFIRMED, 0);
    }

    @Test
    void shouldCompleteAfterEndAndRecordHistoryExactlyOnce() {
        insertBooking(Instant.now().minus(3, ChronoUnit.HOURS));
        assertEquals(BookingStatus.COMPLETED,
                complete.execute(tenantId, bookingId, null).status());
        assertStatusAndHistory(BookingStatus.COMPLETED, 1);
        assertEquals(BookingStatus.CONFIRMED,
                historyRepository.findByBookingId(tenantId, bookingId).getFirst().previousStatus());
        assertEquals(BookingStatus.COMPLETED,
                historyRepository.findByBookingId(tenantId, bookingId).getFirst().newStatus());
        assertThrows(BookingConflictException.class,
                () -> complete.execute(tenantId, bookingId, null));
        assertStatusAndHistory(BookingStatus.COMPLETED, 1);
    }

    @Test
    void shouldRejectNoShowBeforeGracePeriod() {
        insertBooking(Instant.now().minus(5, ChronoUnit.MINUTES));
        assertThrows(BookingConflictException.class,
                () -> noShow.execute(tenantId, bookingId, null));
        assertStatusAndHistory(BookingStatus.CONFIRMED, 0);
    }

    @Test
    void shouldMarkNoShowAfterGracePeriodAndRecordHistoryExactlyOnce() {
        insertBooking(Instant.now().minus(30, ChronoUnit.MINUTES));
        assertEquals(BookingStatus.NO_SHOW,
                noShow.execute(tenantId, bookingId, null).status());
        assertStatusAndHistory(BookingStatus.NO_SHOW, 1);
        assertEquals(BookingStatus.NO_SHOW,
                historyRepository.findByBookingId(tenantId, bookingId).getFirst().newStatus());
        assertThrows(BookingConflictException.class,
                () -> noShow.execute(tenantId, bookingId, null));
        assertStatusAndHistory(BookingStatus.NO_SHOW, 1);
    }

    @Test
    void shouldRejectCompletionUsingStaleAllowedAtAfterReschedule() {
        Instant originalStart = Instant.now().minus(3, ChronoUnit.HOURS);
        insertBooking(originalStart);
        Instant oldEnd = originalStart.plus(75, ChronoUnit.MINUTES);
        moveBookingToFuture();

        assertFalse(repository.updateStatusIfCurrentAndTimeReached(
                tenantId, bookingId, BookingStatus.CONFIRMED,
                BookingStatus.COMPLETED, oldEnd));
        assertStatusAndHistory(BookingStatus.CONFIRMED, 0);
    }

    @Test
    void shouldRejectNoShowUsingStaleAllowedAtAfterReschedule() {
        Instant originalStart = Instant.now().minus(30, ChronoUnit.MINUTES);
        insertBooking(originalStart);
        Instant oldAllowedAt = originalStart.plus(15, ChronoUnit.MINUTES);
        moveBookingToFuture();

        assertFalse(repository.updateStatusIfCurrentAndTimeReached(
                tenantId, bookingId, BookingStatus.CONFIRMED,
                BookingStatus.NO_SHOW, oldAllowedAt));
        assertStatusAndHistory(BookingStatus.CONFIRMED, 0);
    }

    @Test
    void shouldRollbackCompletionIfHistoryInsertFails() {
        insertBooking(Instant.now().minus(3, ChronoUnit.HOURS));
        // O histórico de finalização usa reason=null. A restrição temporária força
        // uma falha real no INSERT, validando o rollback da transação inteira.
        jdbc.execute("""
                ALTER TABLE appointment_status_history
                ADD CONSTRAINT ck_test_finalization_history_failure
                CHECK (reason IS NOT NULL)
                """);
        try {
            assertThrows(DataIntegrityViolationException.class,
                    () -> complete.execute(tenantId, bookingId, null));
            assertStatusAndHistory(BookingStatus.CONFIRMED, 0);
        } finally {
            jdbc.execute("""
                    ALTER TABLE appointment_status_history
                    DROP CONSTRAINT IF EXISTS ck_test_finalization_history_failure
                    """);
        }
    }

    @Test
    void shouldRejectOtherTenantWithoutChangingBooking() {
        insertBooking(Instant.now().minus(3, ChronoUnit.HOURS));
        assertThrows(BookingNotFoundException.class,
                () -> complete.execute(UUID.randomUUID(), bookingId, null));
        assertStatusAndHistory(BookingStatus.CONFIRMED, 0);
    }

    @Test
    void shouldAllowOnlyOneCompletionWhenTwoThreadsCompete() throws Exception {
        insertBooking(Instant.now().minus(3, ChronoUnit.HOURS));
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch release = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            java.util.concurrent.Callable<Boolean> task = () -> {
                ready.countDown();
                if (!release.await(10, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("Timeout sincronizando finalizações");
                }
                try {
                    complete.execute(tenantId, bookingId, null);
                    return true;
                } catch (BookingConflictException exception) {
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
            int successes = (first.get(20, TimeUnit.SECONDS) ? 1 : 0)
                    + (second.get(20, TimeUnit.SECONDS) ? 1 : 0);
            assertEquals(1, successes);
        } finally {
            release.countDown();
        }
        assertStatusAndHistory(BookingStatus.COMPLETED, 1);
    }

    private void assertStatusAndHistory(BookingStatus status, int historyCount) {
        assertEquals(status, repository.findById(tenantId, bookingId).orElseThrow().status());
        assertEquals(historyCount, historyRepository.findByBookingId(tenantId, bookingId).size());
    }

    private void moveBookingToFuture() {
        Instant newStart = Instant.now().plus(2, ChronoUnit.DAYS).truncatedTo(ChronoUnit.HOURS);
        Instant newEnd = newStart.plus(75, ChronoUnit.MINUTES);
        assertEquals(1, jdbc.update("""
                        UPDATE appointments
                           SET start_at = ?, end_at = ?,
                               occupied_start_at = ?, occupied_end_at = ?,
                               updated_at = clock_timestamp()
                         WHERE tenant_id = ? AND id = ? AND status = 'CONFIRMED'
                        """, Timestamp.from(newStart), Timestamp.from(newEnd),
                Timestamp.from(newStart), Timestamp.from(newEnd), tenantId, bookingId));
    }

    private void insertFixtures() {
        UUID categoryId = UUID.randomUUID();
        Instant now = Instant.now();
        jdbc.update("INSERT INTO tenants (id, name, slug) VALUES (?, ?, ?)",
                tenantId, "SpaFlow Finalization Test", "finalization-" + tenantId);
        jdbc.update("INSERT INTO customers (id, tenant_id, full_name, phone) VALUES (?, ?, ?, ?)",
                customerId, tenantId, "Cliente Teste", "119" + customerId.toString().replace("-", "").substring(0, 8));
        jdbc.update("""
                INSERT INTO service_categories (id, tenant_id, name, active, created_at, updated_at)
                VALUES (?, ?, ?, TRUE, ?, ?)
                """, categoryId, tenantId, "Massagens", Timestamp.from(now), Timestamp.from(now));
        jdbc.update("""
                        INSERT INTO spa_services
                            (id, tenant_id, category_id, name, duration_minutes, price, status, created_at, updated_at)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """, serviceId, tenantId, categoryId, "Massagem Relaxante", 75,
                new BigDecimal("150.00"), "ACTIVE", Timestamp.from(now), Timestamp.from(now));
        jdbc.update("""
                        INSERT INTO professionals (id, tenant_id, full_name, status, created_at, updated_at)
                        VALUES (?, ?, ?, ?, ?, ?)
                        """, professionalId, tenantId, "Profissional Teste", "ACTIVE",
                Timestamp.from(now), Timestamp.from(now));
    }

    private void insertBooking(Instant appointmentStart) {
        Instant now = Instant.now();
        Instant end = appointmentStart.plus(75, ChronoUnit.MINUTES);
        jdbc.update("""
                        INSERT INTO appointments (
                            id, tenant_id, customer_id, professional_id, service_id,
                            start_at, end_at, occupied_start_at, occupied_end_at,
                            status, service_name_snapshot, duration_minutes_snapshot,
                            buffer_before_minutes_snapshot, buffer_after_minutes_snapshot,
                            price_snapshot, expires_at, created_at, updated_at
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """, bookingId, tenantId, customerId, professionalId, serviceId,
                Timestamp.from(appointmentStart), Timestamp.from(end),
                Timestamp.from(appointmentStart), Timestamp.from(end),
                "CONFIRMED", "Massagem Relaxante", 75, 0, 0,
                new BigDecimal("150.00"), null,
                Timestamp.from(now), Timestamp.from(now));
    }
}
