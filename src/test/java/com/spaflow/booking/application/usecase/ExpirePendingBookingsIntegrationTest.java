package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.port.out.BookingHistoryRepositoryPort;
import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.domain.model.BookingStatus;
import com.spaflow.booking.domain.model.BookingStatusHistory;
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
@Import(MutableClockTestConfiguration.class)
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

        mutableClock.reset();

        audit = new BookingExpirationAuditTestSupport(jdbc);

        tenantId = UUID.randomUUID();
        customerId = UUID.randomUUID();
        serviceId = UUID.randomUUID();
        professionalId = UUID.randomUUID();
        bookingId = UUID.randomUUID();

        start = Instant.now()
                .plus(7, ChronoUnit.DAYS)
                .truncatedTo(ChronoUnit.HOURS);

        insertTenantFixtures(
                tenantId,
                customerId,
                serviceId,
                professionalId
        );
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

    @Test
    void shouldNotExpireValidBookingWhenJvmClockIsAhead() {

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

        BookingExpirationAuditTestSupport.BookingState before =
                audit.readBooking(tenantId, bookingId);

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
                useCase.execute(100)
        );

        audit.assertUnchanged(
                tenantId,
                bookingId,
                before
        );
    }

    @Test
    void shouldExpireDueBookingWhenJvmClockIsBehind() {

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
                useCase.execute(100)
        );

        Instant after = audit.databaseNow();

        Instant expiredAt = audit.assertExpirationAudit(
                tenantId,
                bookingId
        );

        assertFalse(expiredAt.isBefore(before));

        assertFalse(expiredAt.isAfter(after));

        assertNotEquals(
                mutableClock.instant(),
                expiredAt
        );

        audit.assertExpirationAudit(
                tenantId,
                bookingId
        );
    }

    @Test
    void shouldRollbackEntireBatchWhenSecondHistoryInsertFails() {

        Instant databaseTime = audit.databaseNow();

        UUID secondBookingId = UUID.randomUUID();

        UUID thirdBookingId = UUID.randomUUID();

        insertBooking(
                tenantId,
                bookingId,
                customerId,
                professionalId,
                serviceId,
                start,
                "PENDING_CONFIRMATION",
                databaseTime.minusSeconds(300)
        );

        insertBooking(
                tenantId,
                secondBookingId,
                customerId,
                professionalId,
                serviceId,
                start.plus(3, ChronoUnit.HOURS),
                "PENDING_CONFIRMATION",
                databaseTime.minusSeconds(200)
        );

        insertBooking(
                tenantId,
                thirdBookingId,
                customerId,
                professionalId,
                serviceId,
                start.plus(6, ChronoUnit.HOURS),
                "PENDING_CONFIRMATION",
                databaseTime.minusSeconds(100)
        );

        BookingExpirationAuditTestSupport.BookingState firstBefore = audit.readBooking(
                tenantId,
                bookingId
        );

        BookingExpirationAuditTestSupport.BookingState secondBefore = audit.readBooking(
                tenantId,
                secondBookingId
        );

        BookingExpirationAuditTestSupport.BookingState thirdBefore = audit.readBooking(
                tenantId,
                thirdBookingId
        );

        jdbc.execute("""
                ALTER TABLE appointment_status_history
                ADD CONSTRAINT ck_test_expiration_batch_failure
                CHECK (
                    appointment_id <> '%s'::uuid
                    OR new_status <> 'EXPIRED'
                )
                """.formatted(secondBookingId));

        try {

            DataIntegrityViolationException failure =
                    assertThrows(
                            DataIntegrityViolationException.class,
                            () -> useCase.execute(100)
                    );

            assertTrue(
                    failure.getMostSpecificCause()
                            .getMessage()
                            .contains(
                                    "ck_test_expiration_batch_failure"
                            )
            );

            audit.assertUnchanged(
                    tenantId,
                    bookingId,
                    firstBefore
            );

            audit.assertUnchanged(
                    tenantId,
                    secondBookingId,
                    secondBefore
            );

            audit.assertUnchanged(
                    tenantId,
                    thirdBookingId,
                    thirdBefore
            );

        } finally {

            jdbc.execute("""
                    ALTER TABLE appointment_status_history
                    DROP CONSTRAINT IF EXISTS
                        ck_test_expiration_batch_failure
                    """);
        }

        assertEquals(
                3,
                useCase.execute(100)
        );

        audit.assertExpirationAudit(
                tenantId,
                bookingId
        );

        audit.assertExpirationAudit(
                tenantId,
                secondBookingId
        );

        audit.assertExpirationAudit(
                tenantId,
                thirdBookingId
        );

        assertEquals(
                0,
                useCase.execute(100)
        );

        audit.assertExpirationAudit(
                tenantId,
                bookingId
        );
    }

    @Test
    void shouldPreserveIndividualTransitionTimestampForEveryBooking() {

        Instant databaseTime = audit.databaseNow();

        UUID secondBookingId = UUID.randomUUID();

        UUID thirdBookingId = UUID.randomUUID();

        insertBooking(
                tenantId,
                bookingId,
                customerId,
                professionalId,
                serviceId,
                start,
                "PENDING_CONFIRMATION",
                databaseTime.minusSeconds(300)
        );

        insertBooking(
                tenantId,
                secondBookingId,
                customerId,
                professionalId,
                serviceId,
                start.plus(3, ChronoUnit.HOURS),
                "PENDING_CONFIRMATION",
                databaseTime.minusSeconds(200)
        );

        insertBooking(
                tenantId,
                thirdBookingId,
                customerId,
                professionalId,
                serviceId,
                start.plus(6, ChronoUnit.HOURS),
                "PENDING_CONFIRMATION",
                databaseTime.minusSeconds(100)
        );

        Instant before = audit.databaseNow();

        assertEquals(
                3,
                useCase.execute(100)
        );

        Instant after = audit.databaseNow();

        for (UUID id : List.of(
                bookingId,
                secondBookingId,
                thirdBookingId
        )) {

            Instant transitionTime =
                    audit.assertExpirationAudit(
                            tenantId,
                            id
                    );

            assertFalse(
                    transitionTime.isBefore(before)
            );

            assertFalse(
                    transitionTime.isAfter(after)
            );
        }

        assertEquals(
                0,
                useCase.execute(100)
        );

        audit.assertExpirationAudit(
                tenantId,
                bookingId
        );

        audit.assertExpirationAudit(
                tenantId,
                secondBookingId
        );

        audit.assertExpirationAudit(
                tenantId,
                thirdBookingId
        );

        audit.assertExpirationAudit(
                tenantId,
                bookingId
        );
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

        audit.assertExpirationAudit(
                tenantId,
                bookingId
        );
    }

    @Test
    void shouldBeIdempotent() {
        insertBooking(tenantId, bookingId, customerId, professionalId, serviceId,
                start, "PENDING_CONFIRMATION", Instant.now().minusSeconds(60));

        assertEquals(1, useCase.execute(100));
        assertEquals(0, useCase.execute(100));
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

        UUID confirmedId = UUID.randomUUID();

        insertBooking(
                tenantId,
                confirmedId,
                customerId,
                professionalId,
                serviceId,
                start.plus(3, ChronoUnit.HOURS),
                "CONFIRMED",
                databaseTime.minusSeconds(60)
        );

        var pendingBefore = audit.readBooking(
                tenantId,
                bookingId
        );

        var confirmedBefore = audit.readBooking(
                tenantId,
                confirmedId
        );

        assertEquals(
                0,
                useCase.execute(100)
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
                        confirmedId
                ).orElseThrow().status()
        );

        assertTrue(
                historyRepository.findByBookingId(
                        tenantId,
                        bookingId
                ).isEmpty()
        );

        assertTrue(
                historyRepository.findByBookingId(
                        tenantId,
                        confirmedId
                ).isEmpty()
        );

        audit.assertUnchanged(
                tenantId,
                bookingId,
                pendingBefore
        );

        audit.assertUnchanged(
                tenantId,
                confirmedId,
                confirmedBefore
        );
    }

    @Test
    void shouldRollbackStatusWhenRealHistoryInsertFails() {

        insertBooking(
                tenantId,
                bookingId,
                customerId,
                professionalId,
                serviceId,
                start,
                "PENDING_CONFIRMATION",
                audit.databaseNow().minusSeconds(60)
        );

        var before = audit.readBooking(
                tenantId,
                bookingId
        );

        jdbc.execute("""
                ALTER TABLE appointment_status_history
                ADD CONSTRAINT ck_test_expiration_history_failure
                CHECK (
                    appointment_id <> '%s'::uuid
                    OR new_status <> 'EXPIRED'
                )
                """.formatted(bookingId));

        try {

            DataIntegrityViolationException failure =
                    assertThrows(
                            DataIntegrityViolationException.class,
                            () -> useCase.execute(100)
                    );

            assertTrue(
                    failure.getMostSpecificCause()
                            .getMessage()
                            .contains(
                                    "ck_test_expiration_history_failure"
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
                        ck_test_expiration_history_failure
                    """);
        }

        audit.assertUnchanged(
                tenantId,
                bookingId,
                before
        );

        // Após remover a falha artificial, a operação deve funcionar.
        assertEquals(
                1,
                useCase.execute(100)
        );

        audit.assertExpirationAudit(
                tenantId,
                bookingId
        );

        // O reprocessamento não deve duplicar o histórico.
        assertEquals(
                0,
                useCase.execute(100)
        );

        audit.assertExpirationAudit(
                tenantId,
                bookingId
        );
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

        audit.assertExpirationAudit(
                tenantId,
                bookingId
        );

        audit.assertExpirationAudit(
                secondTenant,
                secondBooking
        );

        audit.assertNoExpirationHistory(
                tenantId,
                secondBooking
        );

        audit.assertNoExpirationHistory(
                secondTenant,
                bookingId
        );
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

        audit.assertExpirationAudit(
                tenantId,
                bookingId
        );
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

        audit.assertExpirationAudit(
                tenantId,
                bookingId
        );
    }

    @Test
    void shouldExpireBookingUsingDatabaseTime() {

        Instant databaseNow = databaseNow();

        insertBooking(
                tenantId,
                bookingId,
                customerId,
                professionalId,
                serviceId,
                start,
                "PENDING_CONFIRMATION",
                databaseNow.minusSeconds(60)
        );

        assertEquals(1, useCase.execute(100));

        assertBookingStatus(
                bookingId,
                BookingStatus.EXPIRED
        );

        assertEquals(
                1,
                historyRepository.findByBookingId(
                        tenantId,
                        bookingId
                ).size()
        );

        audit.assertExpirationAudit(
                tenantId,
                bookingId
        );
    }

    @Test
    void shouldPreserveBookingBeforeDatabaseDeadline() {

        Instant databaseNow = audit.databaseNow();

        insertBooking(
                tenantId,
                bookingId,
                customerId,
                professionalId,
                serviceId,
                start,
                "PENDING_CONFIRMATION",
                databaseNow.plusSeconds(3600)
        );

        var before = audit.readBooking(
                tenantId,
                bookingId
        );

        assertEquals(
                0,
                useCase.execute(100)
        );

        assertBookingStatus(
                bookingId,
                BookingStatus.PENDING_CONFIRMATION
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
    }

    @Test
    void shouldRespectDatabaseBatchLimit() {

        Instant databaseNow = databaseNow();

        UUID secondBookingId = UUID.randomUUID();
        UUID thirdBookingId = UUID.randomUUID();

        insertBooking(
                tenantId,
                bookingId,
                customerId,
                professionalId,
                serviceId,
                start,
                "PENDING_CONFIRMATION",
                databaseNow.minusSeconds(300)
        );

        insertBooking(
                tenantId,
                secondBookingId,
                customerId,
                professionalId,
                serviceId,
                start.plus(3, ChronoUnit.HOURS),
                "PENDING_CONFIRMATION",
                databaseNow.minusSeconds(200)
        );

        insertBooking(
                tenantId,
                thirdBookingId,
                customerId,
                professionalId,
                serviceId,
                start.plus(6, ChronoUnit.HOURS),
                "PENDING_CONFIRMATION",
                databaseNow.minusSeconds(100)
        );

        assertEquals(2, useCase.execute(2));

        assertBookingStatus(
                bookingId,
                BookingStatus.EXPIRED
        );

        assertBookingStatus(
                secondBookingId,
                BookingStatus.EXPIRED
        );

        assertBookingStatus(
                thirdBookingId,
                BookingStatus.PENDING_CONFIRMATION
        );

        assertTrue(
                historyRepository.findByBookingId(
                        tenantId,
                        thirdBookingId
                ).isEmpty()
        );

        assertEquals(1, useCase.execute(2));

        assertBookingStatus(
                thirdBookingId,
                BookingStatus.EXPIRED
        );

        assertEquals(0, useCase.execute(2));

        audit.assertExpirationAudit(
                tenantId,
                bookingId
        );

        audit.assertExpirationAudit(
                tenantId,
                secondBookingId
        );

        audit.assertExpirationAudit(
                tenantId,
                thirdBookingId
        );
    }

    @Test
    void shouldPrioritizeOldestDeadlineRegardlessOfInsertionOrder() {

        Instant databaseNow = databaseNow();

        UUID oldestBookingId = UUID.randomUUID();

        insertBooking(
                tenantId,
                bookingId,
                customerId,
                professionalId,
                serviceId,
                start,
                "PENDING_CONFIRMATION",
                databaseNow.minusSeconds(60)
        );

        insertBooking(
                tenantId,
                oldestBookingId,
                customerId,
                professionalId,
                serviceId,
                start.plus(3, ChronoUnit.HOURS),
                "PENDING_CONFIRMATION",
                databaseNow.minusSeconds(600)
        );

        assertEquals(1, useCase.execute(1));

        assertBookingStatus(
                oldestBookingId,
                BookingStatus.EXPIRED
        );

        assertBookingStatus(
                bookingId,
                BookingStatus.PENDING_CONFIRMATION
        );

        assertEquals(1, useCase.execute(1));

        assertBookingStatus(
                bookingId,
                BookingStatus.EXPIRED
        );

        audit.assertExpirationAudit(
                tenantId,
                oldestBookingId
        );

        audit.assertExpirationAudit(
                tenantId,
                bookingId
        );
    }

    @Test
    void shouldUseBookingIdAsDeadlineTieBreaker() {

        Instant due = audit.databaseNow().minusSeconds(60);

        UUID lowerId = UUID.fromString(
                "00000000-0000-4000-8000-000000000001"
        );

        UUID higherId = UUID.fromString(
                "00000000-0000-4000-8000-000000000002"
        );

        insertBooking(
                tenantId,
                higherId,
                customerId,
                professionalId,
                serviceId,
                start,
                "PENDING_CONFIRMATION",
                due
        );

        insertBooking(
                tenantId,
                lowerId,
                customerId,
                professionalId,
                serviceId,
                start.plus(3, ChronoUnit.HOURS),
                "PENDING_CONFIRMATION",
                due
        );

        var higherBefore = audit.readBooking(
                tenantId,
                higherId
        );

        assertEquals(
                1,
                useCase.execute(1)
        );

        assertBookingStatus(
                lowerId,
                BookingStatus.EXPIRED
        );

        assertBookingStatus(
                higherId,
                BookingStatus.PENDING_CONFIRMATION
        );

        audit.assertExpirationAudit(
                tenantId,
                lowerId
        );

        audit.assertUnchanged(
                tenantId,
                higherId,
                higherBefore
        );

        assertEquals(
                1,
                useCase.execute(1)
        );

        assertBookingStatus(
                higherId,
                BookingStatus.EXPIRED
        );

        audit.assertExpirationAudit(
                tenantId,
                lowerId
        );

        audit.assertExpirationAudit(
                tenantId,
                higherId
        );

        assertEquals(
                0,
                useCase.execute(1)
        );
    }

    @Test
    void shouldExpireBookingAfterDeadlineWithinExistingTransaction() {

        insertBooking(
                tenantId,
                bookingId,
                customerId,
                professionalId,
                serviceId,
                start,
                "PENDING_CONFIRMATION",
                databaseNow().plusSeconds(3600)
        );

        TransactionTemplate transaction =
                new TransactionTemplate(transactionManager);

        transaction.setTimeout(15);

        transaction.executeWithoutResult(status -> {

            jdbc.execute(
                    "SET LOCAL statement_timeout = '10s'"
            );

            int updated = jdbc.update("""
                            UPDATE appointments
                               SET expires_at =
                                   clock_timestamp() + INTERVAL '1 second'
                             WHERE tenant_id = ?
                               AND id = ?
                            """,
                    tenantId,
                    bookingId
            );

            assertEquals(1, updated);

            Boolean deadlineAfterTransactionStart =
                    jdbc.queryForObject("""
                                    SELECT expires_at > transaction_timestamp()
                                      FROM appointments
                                     WHERE tenant_id = ?
                                       AND id = ?
                                    """,
                            Boolean.class,
                            tenantId,
                            bookingId
                    );

            assertEquals(
                    Boolean.TRUE,
                    deadlineAfterTransactionStart
            );

            jdbc.execute("SELECT pg_sleep(1.5)");

            Boolean deadlineReached =
                    jdbc.queryForObject("""
                                    SELECT expires_at <= statement_timestamp()
                                      FROM appointments
                                     WHERE tenant_id = ?
                                       AND id = ?
                                    """,
                            Boolean.class,
                            tenantId,
                            bookingId
                    );

            assertEquals(Boolean.TRUE, deadlineReached);

            assertEquals(1, useCase.execute(100));

            assertBookingStatus(
                    bookingId,
                    BookingStatus.EXPIRED
            );
        });

        assertBookingStatus(
                bookingId,
                BookingStatus.EXPIRED
        );

        assertEquals(
                1,
                historyRepository.findByBookingId(
                        tenantId,
                        bookingId
                ).size()
        );

        audit.assertExpirationAudit(
                tenantId,
                bookingId
        );
    }

    private Instant databaseNow() {

        Timestamp timestamp = jdbc.queryForObject(
                "SELECT clock_timestamp()",
                Timestamp.class
        );

        assertNotNull(timestamp);

        return timestamp.toInstant();
    }

    private void assertBookingStatus(
            UUID id,
            BookingStatus expected
    ) {

        BookingStatus actual = bookingRepository
                .findById(tenantId, id)
                .orElseThrow()
                .status();

        assertEquals(expected, actual);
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
