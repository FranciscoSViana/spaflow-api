package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.port.out.BookingHistoryRepositoryPort;
import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.domain.model.BookingStatus;
import com.spaflow.booking.support.BookingExpirationAuditTestSupport;
import com.spaflow.shared.support.MutableClock;
import com.spaflow.shared.support.MutableClockTestConfiguration;
import com.spaflow.shared.support.TestJwtKeys;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.IllegalTransactionStateException;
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
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
@SpringBootTest(properties = "spaflow.booking.expiration.enabled=false")
@Import(MutableClockTestConfiguration.class)
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.AFTER_CLASS
)
class ExpireProfessionalPendingBookingsIntegrationTest {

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
    private ExpireProfessionalPendingBookingsUseCase useCase;

    @Autowired
    private BookingRepositoryPort bookingRepository;

    @Autowired
    private BookingHistoryRepositoryPort historyRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private MutableClock mutableClock;

    private BookingExpirationAuditTestSupport audit;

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

        mutableClock.reset();

        audit = new BookingExpirationAuditTestSupport(jdbc);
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

    @AfterEach
    void restoreClock() {
        mutableClock.reset();
    }

    private int expire(UUID tenant, UUID professional, Instant from, Instant to) {
        Integer result = new TransactionTemplate(transactionManager).execute(
                status -> useCase.execute(tenant, professional, from, to));
        return Objects.requireNonNull(result);
    }

    @Test
    void shouldNotExpireOverlappingBookingWhenJvmClockIsAhead() {

        Instant databaseTime = audit.databaseNow();

        Instant deadline = databaseTime.plusSeconds(120);

        insertBooking(
                tenantId,
                bookingId,
                customerId,
                professionalId,
                serviceId,
                start,
                "PENDING_CONFIRMATION",
                deadline
        );

        var before = audit.readBooking(
                tenantId,
                bookingId
        );

        mutableClock.setInstant(
                databaseTime.plusSeconds(300)
        );

        assertTrue(
                mutableClock.instant().isAfter(deadline)
        );

        assertTrue(
                audit.databaseNow().isBefore(deadline)
        );

        assertEquals(
                0,
                expire(
                        tenantId,
                        professionalId,
                        start,
                        start.plus(75, ChronoUnit.MINUTES)
                )
        );

        audit.assertUnchanged(
                tenantId,
                bookingId,
                before
        );
    }

    @Test
    void shouldExpireOverlappingBookingWhenJvmClockIsBehind() {

        Instant databaseTime = audit.databaseNow();

        Instant deadline = databaseTime.minusSeconds(120);

        insertBooking(
                tenantId,
                bookingId,
                customerId,
                professionalId,
                serviceId,
                start,
                "PENDING_CONFIRMATION",
                deadline
        );

        mutableClock.setInstant(
                databaseTime.minusSeconds(300)
        );

        assertTrue(
                mutableClock.instant().isBefore(deadline)
        );

        Instant before = audit.databaseNow();

        assertEquals(
                1,
                expire(
                        tenantId,
                        professionalId,
                        start,
                        start.plus(75, ChronoUnit.MINUTES)
                )
        );

        Instant after = audit.databaseNow();

        Instant expiredAt = audit.assertExpirationAudit(
                tenantId,
                bookingId
        );

        assertFalse(
                expiredAt.isBefore(before)
        );

        assertFalse(
                expiredAt.isAfter(after)
        );

        assertNotEquals(
                mutableClock.instant(),
                expiredAt
        );
    }

    @Test
    void shouldRestoreBookingAndHistoryWhenOuterTransactionRollsBack() {

        insertBooking(
                tenantId,
                bookingId,
                customerId,
                professionalId,
                serviceId,
                start,
                "PENDING_CONFIRMATION",
                audit.databaseNow().minusSeconds(120)
        );

        BookingExpirationAuditTestSupport.BookingState before = audit.readBooking(
                tenantId,
                bookingId
        );

        TransactionTemplate transaction =
                new TransactionTemplate(
                        transactionManager
                );

        transaction.setTimeout(15);

        transaction.executeWithoutResult(status -> {

            assertEquals(
                    1,
                    useCase.execute(
                            tenantId,
                            professionalId,
                            start,
                            start.plus(
                                    75,
                                    ChronoUnit.MINUTES
                            )
                    )
            );

            audit.assertExpirationAudit(
                    tenantId,
                    bookingId
            );

            status.setRollbackOnly();
        });

        audit.assertUnchanged(
                tenantId,
                bookingId,
                before
        );

        assertEquals(
                1,
                expire(
                        tenantId,
                        professionalId,
                        start,
                        start.plus(75, ChronoUnit.MINUTES)
                )
        );

        audit.assertExpirationAudit(
                tenantId,
                bookingId
        );
    }

    @Test
    void shouldRejectExecutionWithoutActiveTransaction() {

        insertBooking(
                tenantId,
                bookingId,
                customerId,
                professionalId,
                serviceId,
                start,
                "PENDING_CONFIRMATION",
                audit.databaseNow().minusSeconds(120)
        );

        var before = audit.readBooking(
                tenantId,
                bookingId
        );

        assertThrows(
                IllegalTransactionStateException.class,
                () -> useCase.execute(
                        tenantId,
                        professionalId,
                        start,
                        start.plus(75, ChronoUnit.MINUTES)
                )
        );

        audit.assertUnchanged(
                tenantId,
                bookingId,
                before
        );
    }

    @Test
    void shouldExpireOnlyOverlappingDueBookingAndWriteOneHistory() {
        insertBooking(tenantId, bookingId, customerId, professionalId, serviceId,
                start, "PENDING_CONFIRMATION", Instant.now().minusSeconds(120));
        UUID other = UUID.randomUUID();
        insertBooking(tenantId, other, customerId, professionalId, serviceId,
                start.plus(3, ChronoUnit.HOURS), "PENDING_CONFIRMATION", Instant.now().minusSeconds(120));

        assertEquals(1, expire(tenantId, professionalId, start.plusSeconds(60), start.plusSeconds(120)));
        assertEquals(BookingStatus.EXPIRED, bookingRepository.findById(tenantId, bookingId).orElseThrow().status());
        assertEquals(BookingStatus.PENDING_CONFIRMATION, bookingRepository.findById(tenantId, other).orElseThrow().status());
        var histories = historyRepository.findByBookingId(tenantId, bookingId);
        assertEquals(1, histories.size());
        assertEquals(BookingStatus.PENDING_CONFIRMATION, histories.getFirst().previousStatus());
        assertEquals(BookingStatus.EXPIRED, histories.getFirst().newStatus());
        assertEquals(0, expire(tenantId, professionalId, start.plusSeconds(60), start.plusSeconds(120)));
        assertEquals(1, historyRepository.findByBookingId(tenantId, bookingId).size());

        audit.assertExpirationAudit(
                tenantId,
                bookingId
        );
    }

    @Test
    void shouldNotExpireFutureOrConfirmedBookings() {

        Instant databaseTime = audit.databaseNow();

        insertBooking(
                tenantId,
                bookingId,
                customerId,
                professionalId,
                serviceId,
                start,
                "PENDING_CONFIRMATION",
                databaseTime.plusSeconds(3600)
        );

        UUID confirmed = UUID.randomUUID();

        insertBooking(
                tenantId,
                confirmed,
                customerId,
                professionalId,
                serviceId,
                start.plus(3, ChronoUnit.HOURS),
                "CONFIRMED",
                databaseTime.minusSeconds(120)
        );

        var pendingBefore = audit.readBooking(
                tenantId,
                bookingId
        );

        var confirmedBefore = audit.readBooking(
                tenantId,
                confirmed
        );

        assertEquals(
                0,
                expire(
                        tenantId,
                        professionalId,
                        start,
                        start.plus(5, ChronoUnit.HOURS)
                )
        );

        assertEquals(
                BookingStatus.PENDING_CONFIRMATION,
                bookingRepository.findById(
                        tenantId,
                        bookingId
                ).orElseThrow().status()
        );

        assertEquals(
                BookingStatus.CONFIRMED,
                bookingRepository.findById(
                        tenantId,
                        confirmed
                ).orElseThrow().status()
        );

        audit.assertUnchanged(
                tenantId,
                bookingId,
                pendingBefore
        );

        audit.assertUnchanged(
                tenantId,
                confirmed,
                confirmedBefore
        );
    }

    @Test
    void shouldNotExpireOtherProfessionalOrTenant() {

        UUID secondProfessional = UUID.randomUUID();

        Instant now = audit.databaseNow();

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
                secondProfessional,
                tenantId,
                "Outro profissional",
                Timestamp.from(now),
                Timestamp.from(now)
        );

        insertBooking(
                tenantId,
                bookingId,
                customerId,
                professionalId,
                serviceId,
                start,
                "PENDING_CONFIRMATION",
                now.minusSeconds(120)
        );

        UUID otherProfessionalBooking = UUID.randomUUID();

        insertBooking(
                tenantId,
                otherProfessionalBooking,
                customerId,
                secondProfessional,
                serviceId,
                start,
                "PENDING_CONFIRMATION",
                now.minusSeconds(120)
        );

        UUID otherTenant = UUID.randomUUID();
        UUID otherCustomer = UUID.randomUUID();
        UUID otherService = UUID.randomUUID();
        UUID otherProfessional = UUID.randomUUID();
        UUID otherBooking = UUID.randomUUID();

        insertTenantFixtures(
                otherTenant,
                otherCustomer,
                otherService,
                otherProfessional
        );

        insertBooking(
                otherTenant,
                otherBooking,
                otherCustomer,
                otherProfessional,
                otherService,
                start,
                "PENDING_CONFIRMATION",
                now.minusSeconds(120)
        );

        var otherProfessionalBefore = audit.readBooking(
                tenantId,
                otherProfessionalBooking
        );

        var otherTenantBefore = audit.readBooking(
                otherTenant,
                otherBooking
        );

        assertEquals(
                1,
                expire(
                        tenantId,
                        professionalId,
                        start,
                        start.plus(75, ChronoUnit.MINUTES)
                )
        );

        assertEquals(
                BookingStatus.EXPIRED,
                bookingRepository.findById(
                        tenantId,
                        bookingId
                ).orElseThrow().status()
        );

        assertEquals(
                BookingStatus.PENDING_CONFIRMATION,
                bookingRepository.findById(
                        tenantId,
                        otherProfessionalBooking
                ).orElseThrow().status()
        );

        assertEquals(
                BookingStatus.PENDING_CONFIRMATION,
                bookingRepository.findById(
                        otherTenant,
                        otherBooking
                ).orElseThrow().status()
        );

        assertTrue(
                historyRepository.findByBookingId(
                        otherTenant,
                        otherBooking
                ).isEmpty()
        );

        audit.assertExpirationAudit(
                tenantId,
                bookingId
        );

        audit.assertUnchanged(
                tenantId,
                otherProfessionalBooking,
                otherProfessionalBefore
        );

        audit.assertUnchanged(
                otherTenant,
                otherBooking,
                otherTenantBefore
        );

        audit.assertNoExpirationHistory(
                otherTenant,
                bookingId
        );

        audit.assertNoExpirationHistory(
                tenantId,
                otherBooking
        );
    }

    @Test
    void shouldReleaseIntervalAfterExpiration() {
        insertBooking(tenantId, bookingId, customerId, professionalId, serviceId,
                start, "PENDING_CONFIRMATION", Instant.now().minusSeconds(120));
        assertEquals(1, expire(tenantId, professionalId, start, start.plus(75, ChronoUnit.MINUTES)));
        UUID replacement = UUID.randomUUID();
        assertDoesNotThrow(() -> insertBooking(tenantId, replacement, customerId, professionalId, serviceId,
                start, "PENDING_CONFIRMATION", Instant.now().plusSeconds(1800)));
        assertEquals(BookingStatus.PENDING_CONFIRMATION,
                bookingRepository.findById(tenantId, replacement).orElseThrow().status());

        audit.assertExpirationAudit(
                tenantId,
                bookingId
        );
    }

    @Test
    void shouldRollbackWhenHistoryInsertFails() {

        insertBooking(
                tenantId,
                bookingId,
                customerId,
                professionalId,
                serviceId,
                start,
                "PENDING_CONFIRMATION",
                audit.databaseNow().minusSeconds(120)
        );

        var before = audit.readBooking(
                tenantId,
                bookingId
        );

        jdbc.execute("""
                ALTER TABLE appointment_status_history
                ADD CONSTRAINT ck_test_targeted_expiration_history_failure
                CHECK (
                    appointment_id <> '%s'::uuid
                    OR new_status <> 'EXPIRED'
                )
                """.formatted(bookingId));

        try {

            DataIntegrityViolationException failure =
                    assertThrows(
                            DataIntegrityViolationException.class,
                            () -> expire(
                                    tenantId,
                                    professionalId,
                                    start,
                                    start.plus(
                                            75,
                                            ChronoUnit.MINUTES
                                    )
                            )
                    );

            assertTrue(
                    failure.getMostSpecificCause()
                            .getMessage()
                            .contains(
                                    "ck_test_targeted_expiration_history_failure"
                            )
            );

            assertEquals(
                    BookingStatus.PENDING_CONFIRMATION,
                    bookingRepository.findById(
                            tenantId,
                            bookingId
                    ).orElseThrow().status()
            );

            assertTrue(
                    historyRepository.findByBookingId(
                            tenantId,
                            bookingId
                    ).isEmpty()
            );

            audit.assertUnchanged(
                    tenantId,
                    bookingId,
                    before
            );

        } finally {

            jdbc.execute("""
                    ALTER TABLE appointment_status_history
                    DROP CONSTRAINT IF EXISTS
                        ck_test_targeted_expiration_history_failure
                    """);
        }

        audit.assertUnchanged(
                tenantId,
                bookingId,
                before
        );

        assertEquals(
                1,
                expire(
                        tenantId,
                        professionalId,
                        start,
                        start.plus(75, ChronoUnit.MINUTES)
                )
        );

        audit.assertExpirationAudit(
                tenantId,
                bookingId
        );

        assertEquals(
                0,
                expire(
                        tenantId,
                        professionalId,
                        start,
                        start.plus(75, ChronoUnit.MINUTES)
                )
        );

        audit.assertExpirationAudit(
                tenantId,
                bookingId
        );
    }

    @Test
    void shouldExpireExactlyOnceWhenWorkersCompete() throws Exception {
        insertBooking(tenantId, bookingId, customerId, professionalId, serviceId,
                start, "PENDING_CONFIRMATION", Instant.now().minusSeconds(120));
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch release = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Callable<Integer> task = () -> {
                ready.countDown();
                if (!release.await(10, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("Timeout sincronizando workers");
                }
                return expire(tenantId, professionalId, start, start.plus(75, ChronoUnit.MINUTES));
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

        audit.assertExpirationAudit(
                tenantId,
                bookingId
        );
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
