package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.port.out.BookingHistoryRepositoryPort;
import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.domain.exception.BookingConflictException;
import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.domain.model.BookingActorType;
import com.spaflow.booking.domain.model.BookingStatus;
import com.spaflow.booking.support.PostgresConcurrencyTestSupport;
import com.spaflow.shared.application.port.out.DatabaseTimePort;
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
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.AopTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@Testcontainers
@SpringBootTest(properties = "spaflow.booking.expiration.enabled=false")
@Import(MutableClockTestConfiguration.class)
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

    @MockitoSpyBean
    private BookingRepositoryPort bookingRepository;

    @Autowired
    private BookingHistoryRepositoryPort historyRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private MutableClock mutableClock;

    @Autowired
    private DatabaseTimePort databaseTime;

    private UUID changedBy;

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

        tenantId = UUID.randomUUID();
        customerId = UUID.randomUUID();
        serviceId = UUID.randomUUID();
        professionalId = UUID.randomUUID();
        bookingId = UUID.randomUUID();
        changedBy = UUID.randomUUID();

        start = databaseTime.now()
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

        insertPending(
                databaseTime.now().plusSeconds(3600)
        );

        Instant before = databaseTime.now();

        Booking confirmed = confirm();

        Instant after = databaseTime.now();

        assertEquals(
                BookingStatus.CONFIRMED,
                confirmed.status()
        );

        Instant occurredAt =
                assertConfirmationAudit(changedBy);

        assertTimestampWithin(
                occurredAt,
                before,
                after
        );

        assertEquals(0, expire());

        assertEquals(
                BookingStatus.CONFIRMED,
                reload().status()
        );

        assertEquals(
                occurredAt,
                assertConfirmationAudit(changedBy)
        );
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

    @Test
    void shouldConfirmValidBookingWhenJvmClockIsAhead() {

        Instant now = databaseTime.now();

        Instant deadline = now.plusSeconds(120);

        insertPending(deadline);

        Booking original = reload();

        mutableClock.setInstant(
                now.plusSeconds(300)
        );

        assertTrue(
                mutableClock.instant()
                        .isAfter(deadline)
        );

        assertTrue(
                databaseTime.now()
                        .isBefore(deadline)
        );

        Instant before = databaseTime.now();

        Booking confirmed = confirm();

        Instant after = databaseTime.now();

        assertEquals(
                BookingStatus.CONFIRMED,
                confirmed.status()
        );

        Instant occurredAt =
                assertConfirmationAudit(changedBy);

        assertTimestampWithin(
                occurredAt,
                before,
                after
        );

        assertNotEquals(
                mutableClock.instant(),
                occurredAt
        );

        assertEquals(
                original.scheduleRevision(),
                confirmed.scheduleRevision()
        );

        assertEquals(
                original.expiresAt(),
                confirmed.expiresAt()
        );

        assertEquals(
                original.start(),
                confirmed.start()
        );

        assertEquals(
                original.end(),
                confirmed.end()
        );

        assertEquals(0, expire());
    }

    @Test
    void shouldRejectExpiredBookingWhenJvmClockIsBehind() {

        Instant now = databaseTime.now();

        Instant deadline = now.minusSeconds(120);

        insertPending(deadline);

        Booking original = reload();

        mutableClock.setInstant(
                now.minusSeconds(300)
        );

        assertTrue(
                mutableClock.instant()
                        .isBefore(deadline)
        );

        assertFalse(
                databaseTime.now()
                        .isBefore(deadline)
        );

        assertThrows(
                BookingConflictException.class,
                this::confirm
        );

        assertUnchanged(original);
    }

    @Test
    void shouldRejectBookingThatAlreadyStartedAccordingToDatabase() {

        Instant now = databaseTime.now();

        start = now.minusSeconds(120);

        insertPending(now.plusSeconds(300));

        Booking original = reload();

        mutableClock.setInstant(
                now.minusSeconds(600)
        );

        assertTrue(
                mutableClock.instant()
                        .isBefore(original.start())
        );

        assertFalse(
                databaseTime.now()
                        .isBefore(original.start())
        );

        assertThrows(
                BookingConflictException.class,
                this::confirm
        );

        assertUnchanged(original);
    }

    @Test
    void shouldRejectRepeatedConfirmationWithoutDuplicatingHistory() {

        insertPending(
                databaseTime.now().plusSeconds(600)
        );

        Booking confirmed = confirm();

        Instant occurredAt =
                assertConfirmationAudit(changedBy);

        assertThrows(
                BookingConflictException.class,
                this::confirm
        );

        assertEquals(
                confirmed,
                reload()
        );

        assertEquals(
                occurredAt,
                assertConfirmationAudit(changedBy)
        );
    }

    @Test
    void shouldConfirmExactlyOnceWhenTwoAdministratorsCompete()
            throws Exception {

        insertPending(
                databaseTime.now().plusSeconds(600)
        );

        UUID firstActor = UUID.randomUUID();

        UUID secondActor = UUID.randomUUID();

        CountDownLatch ready =
                new CountDownLatch(2);

        CountDownLatch release =
                new CountDownLatch(1);

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        try {

            Future<Boolean> first = executor.submit(
                    () -> attemptConfirmation(
                            firstActor,
                            ready,
                            release
                    )
            );

            Future<Boolean> second = executor.submit(
                    () -> attemptConfirmation(
                            secondActor,
                            ready,
                            release
                    )
            );

            assertTrue(
                    ready.await(
                            10,
                            TimeUnit.SECONDS
                    )
            );

            release.countDown();

            boolean firstSucceeded =
                    first.get(
                            20,
                            TimeUnit.SECONDS
                    );

            boolean secondSucceeded =
                    second.get(
                            20,
                            TimeUnit.SECONDS
                    );

            assertTrue(
                    firstSucceeded ^ secondSucceeded
            );

            UUID winner = firstSucceeded
                    ? firstActor
                    : secondActor;

            assertConfirmationAudit(winner);

        } finally {

            release.countDown();

            executor.shutdownNow();

            assertTrue(
                    executor.awaitTermination(
                            30,
                            TimeUnit.SECONDS
                    )
            );
        }
    }

    @Test
    void shouldRollbackConfirmationWhenHistoryInsertFails() {

        insertPending(
                databaseTime.now().plusSeconds(600)
        );

        Booking original = reload();

        jdbc.execute(
                """
                ALTER TABLE appointment_status_history
                ADD CONSTRAINT ck_test_confirmation_history_failure
                CHECK (
                    appointment_id <> '%s'::uuid
                    OR new_status <> 'CONFIRMED'
                )
                """.formatted(bookingId)
        );

        try {

            DataIntegrityViolationException failure =
                    assertThrows(
                            DataIntegrityViolationException.class,
                            this::confirm
                    );

            assertTrue(
                    failure.getMostSpecificCause()
                            .getMessage()
                            .contains(
                                    "ck_test_confirmation_history_failure"
                            )
            );

            assertUnchanged(original);

        } finally {

            jdbc.execute(
                    """
                    ALTER TABLE appointment_status_history
                    DROP CONSTRAINT IF EXISTS
                        ck_test_confirmation_history_failure
                    """
            );
        }

        assertUnchanged(original);

        confirm();

        assertConfirmationAudit(changedBy);
    }

    @Test
    void shouldRollbackConfirmationWhenOuterTransactionRollsBack() {

        insertPending(
                databaseTime.now().plusSeconds(600)
        );

        Booking original = reload();

        TransactionTemplate transaction =
                new TransactionTemplate(
                        transactionManager
                );

        transaction.setTimeout(15);

        transaction.executeWithoutResult(status -> {

            Booking confirmed = confirm();

            assertEquals(
                    BookingStatus.CONFIRMED,
                    confirmed.status()
            );

            assertConfirmationAudit(changedBy);

            status.setRollbackOnly();
        });

        assertUnchanged(original);

        confirm();

        assertConfirmationAudit(changedBy);
    }

    @Test
    void shouldRejectConfirmationWhenDeadlineExpiresWhileWaitingForRowLock()
            throws Exception {

        Instant deadline =
                databaseTime.now().plusSeconds(10);

        insertPending(deadline);

        Booking original = reload();

        CompletableFuture<Integer> blockerPid =
                new CompletableFuture<>();

        CountDownLatch releaseRow =
                new CountDownLatch(1);

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        try {

            Future<?> blocker = executor.submit(() -> {

                try {

                    TransactionTemplate transaction =
                            new TransactionTemplate(
                                    transactionManager
                            );

                    transaction.setTimeout(40);

                    transaction.executeWithoutResult(status -> {

                        bookingRepository.findByIdForUpdate(
                                tenantId,
                                bookingId
                        ).orElseThrow();

                        blockerPid.complete(
                                PostgresConcurrencyTestSupport
                                        .currentBackendPid(jdbc)
                        );

                        awaitRelease(releaseRow);
                    });

                } catch (RuntimeException | Error exception) {

                    blockerPid.completeExceptionally(
                            exception
                    );

                    throw exception;
                }
            });

            int pid = blockerPid.get(
                    10,
                    TimeUnit.SECONDS
            );

            assertTrue(
                    databaseTime.now()
                            .isBefore(deadline)
            );

            Future<Throwable> confirmation =
                    executor.submit(() -> {

                        try {

                            confirm();

                            return null;

                        } catch (BookingConflictException exception) {

                            return exception;
                        }
                    });

            PostgresConcurrencyTestSupport
                    .awaitBlockedSessions(
                            jdbc,
                            pid,
                            1,
                            Duration.ofSeconds(8)
                    );

            assertFalse(confirmation.isDone());

            awaitDatabaseDeadline(deadline);

            releaseRow.countDown();

            blocker.get(
                    15,
                    TimeUnit.SECONDS
            );

            Throwable failure = confirmation.get(
                    15,
                    TimeUnit.SECONDS
            );

            assertInstanceOf(
                    BookingConflictException.class,
                    failure
            );

            assertUnchanged(original);

        } finally {

            releaseRow.countDown();

            executor.shutdownNow();

            assertTrue(
                    executor.awaitTermination(
                            30,
                            TimeUnit.SECONDS
                    )
            );
        }
    }

    @Test
    void shouldRejectConfirmationWhenDeadlineExpiresBetweenJavaValidationAndSqlUpdate() throws Exception {

        Instant deadline = databaseTime.now().plusSeconds(5);

        insertPending(deadline);

        Booking original = reload();

        BookingRepositoryPort spy =
                AopTestUtils.getUltimateTargetObject(
                        bookingRepository
                );

        AtomicBoolean reachedSql = new AtomicBoolean(false);

        AtomicBoolean rejectedByDatabase =
                new AtomicBoolean(false);

        doAnswer(invocation -> {

            reachedSql.set(true);

            // A validação Java já foi executada.
            // O prazo ainda deve estar válido neste ponto.
            assertTrue(
                    databaseTime.now().isBefore(deadline),
                    "O prazo expirou antes da fronteira SQL."
            );

            // Aguardar a expiração utilizando o relógio
            // real do PostgreSQL.
            awaitDatabaseDeadline(deadline);

            assertFalse(
                    databaseTime.now().isBefore(deadline)
            );

            // Executar implementação real do repositório.
            @SuppressWarnings("unchecked")
            Optional<Instant> result =
                    (Optional<Instant>) invocation.callRealMethod();

            rejectedByDatabase.set(result.isEmpty());

            assertTrue(
                    result.isEmpty(),
                    "O PostgreSQL deveria rejeitar a confirmação."
            );

            return result;

        }).when(spy).confirmPendingIfNotExpired(
                tenantId,
                bookingId
        );

        try {

            assertThrows(
                    BookingConflictException.class,
                    this::confirm
            );

            assertTrue(
                    reachedSql.get(),
                    "A confirmação não alcançou a atualização SQL."
            );

            assertTrue(
                    rejectedByDatabase.get(),
                    "A rejeição deveria ocorrer no PostgreSQL."
            );

            verify(spy, times(1))
                    .confirmPendingIfNotExpired(
                            tenantId,
                            bookingId
                    );

            assertUnchanged(original);

        } finally {

            reset(spy);
        }

        // O agendamento continua pendente fisicamente,
        // mas já está vencido e deve ser processado
        // pelo mecanismo de expiração.

        assertEquals(1, expire());

        assertEquals(0, expire());

        Booking expired = reload();

        assertEquals(
                BookingStatus.EXPIRED,
                expired.status()
        );

        assertEquals(
                original.scheduleRevision(),
                expired.scheduleRevision()
        );

        var histories =
                historyRepository.findByBookingId(
                        tenantId,
                        bookingId
                );

        assertEquals(1, histories.size());

        var history = histories.getFirst();

        assertEquals(
                BookingStatus.PENDING_CONFIRMATION,
                history.previousStatus()
        );

        assertEquals(
                BookingStatus.EXPIRED,
                history.newStatus()
        );

        assertEquals(
                BookingActorType.SYSTEM,
                history.actorType()
        );

        assertNull(history.changedBy());

        assertNull(history.actorCustomerId());

        assertEquals(
                expired.updatedAt(),
                history.changedAt()
        );

        assertFalse(
                history.changedAt().isBefore(deadline)
        );
    }

    @Test
    void shouldRejectConfirmationWhenAppointmentStartsBetweenJavaValidationAndSqlUpdate() throws Exception {

        start = databaseTime.now().plusSeconds(5);

        Instant deadline = start.plusSeconds(3600);

        insertPending(deadline);

        Booking original = reload();

        BookingRepositoryPort spy =
                AopTestUtils.getUltimateTargetObject(
                        bookingRepository
                );

        AtomicBoolean reachedSql =
                new AtomicBoolean(false);

        AtomicBoolean rejectedByDatabase =
                new AtomicBoolean(false);

        doAnswer(invocation -> {

            reachedSql.set(true);

            assertTrue(
                    databaseTime.now().isBefore(
                            original.start()
                    ),
                    "O atendimento começou antes da fronteira SQL."
            );

            awaitDatabaseDeadline(original.start());

            Instant now = databaseTime.now();

            assertFalse(
                    now.isBefore(original.start())
            );

            // Garantir que a rejeição ocorre pelo início
            // do atendimento, e não pela expiração.
            assertTrue(
                    now.isBefore(original.expiresAt())
            );

            @SuppressWarnings("unchecked")
            Optional<Instant> result =
                    (Optional<Instant>) invocation.callRealMethod();

            rejectedByDatabase.set(result.isEmpty());

            assertTrue(result.isEmpty());

            return result;

        }).when(spy).confirmPendingIfNotExpired(
                tenantId,
                bookingId
        );

        try {

            assertThrows(
                    BookingConflictException.class,
                    this::confirm
            );

            assertTrue(reachedSql.get());

            assertTrue(rejectedByDatabase.get());

            verify(spy, times(1))
                    .confirmPendingIfNotExpired(
                            tenantId,
                            bookingId
                    );

            assertUnchanged(original);

        } finally {

            reset(spy);
        }
    }

    private void awaitRelease(
            CountDownLatch latch
    ) {

        try {

            if (!latch.await(
                    30,
                    TimeUnit.SECONDS
            )) {

                throw new IllegalStateException(
                        "Timeout aguardando liberação da linha."
                );
            }

        } catch (InterruptedException exception) {

            Thread.currentThread().interrupt();

            throw new IllegalStateException(
                    "Thread interrompida.",
                    exception
            );
        }
    }

    private void awaitDatabaseDeadline(
            Instant deadline
    ) throws InterruptedException {

        long startedAt = System.nanoTime();

        long timeout =
                Duration.ofSeconds(20).toNanos();

        while (
                System.nanoTime() - startedAt < timeout
        ) {

            if (!databaseTime.now()
                    .isBefore(deadline)) {

                return;
            }

            TimeUnit.MILLISECONDS.sleep(50);
        }

        throw new AssertionError(
                "O prazo não expirou dentro do tempo esperado."
        );
    }

    private boolean attemptConfirmation(
            UUID actor,
            CountDownLatch ready,
            CountDownLatch release
    ) throws InterruptedException {

        ready.countDown();

        if (!release.await(
                10,
                TimeUnit.SECONDS
        )) {

            throw new IllegalStateException(
                    "Timeout aguardando confirmação concorrente."
            );
        }

        try {

            confirmBooking.execute(
                    tenantId,
                    bookingId,
                    actor
            );

            return true;

        } catch (BookingConflictException exception) {

            return false;
        }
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

    private Booking reload() {

        return bookingRepository.findById(
                tenantId,
                bookingId
        ).orElseThrow();
    }

    private Booking confirm() {

        return confirmBooking.execute(
                tenantId,
                bookingId,
                changedBy
        );
    }

    private void insertPending(Instant deadline) {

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
    }

    private Instant assertConfirmationAudit(
            UUID expectedActor
    ) {

        Booking persisted = reload();

        assertEquals(
                BookingStatus.CONFIRMED,
                persisted.status()
        );

        var histories =
                historyRepository.findByBookingId(
                        tenantId,
                        bookingId
                );

        assertEquals(1, histories.size());

        var history = histories.getFirst();

        assertEquals(
                tenantId,
                history.tenantId()
        );

        assertEquals(
                bookingId,
                history.bookingId()
        );

        assertEquals(
                BookingStatus.PENDING_CONFIRMATION,
                history.previousStatus()
        );

        assertEquals(
                BookingStatus.CONFIRMED,
                history.newStatus()
        );

        assertEquals(
                BookingActorType.ADMIN_USER,
                history.actorType()
        );

        assertEquals(
                expectedActor,
                history.changedBy()
        );

        assertNull(history.actorCustomerId());

        assertNull(history.reason());

        assertEquals(
                persisted.updatedAt(),
                history.changedAt()
        );

        assertEquals(
                0,
                history.changedAt().getNano() % 1_000
        );

        assertTrue(
                history.changedAt()
                        .isBefore(persisted.expiresAt())
        );

        assertTrue(
                history.changedAt()
                        .isBefore(persisted.start())
        );

        return history.changedAt();
    }

    private void assertUnchanged(Booking expected) {

        assertEquals(expected, reload());

        assertTrue(
                historyRepository.findByBookingId(
                        tenantId,
                        bookingId
                ).isEmpty()
        );
    }

    private void assertTimestampWithin(
            Instant occurredAt,
            Instant before,
            Instant after
    ) {

        assertFalse(occurredAt.isBefore(before));

        assertFalse(occurredAt.isAfter(after));
    }
}
