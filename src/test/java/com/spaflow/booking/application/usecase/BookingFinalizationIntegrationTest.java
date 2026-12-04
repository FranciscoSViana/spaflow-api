package com.spaflow.booking.application.usecase;

import com.spaflow.availability.application.port.out.BookingOccupancyPort;
import com.spaflow.booking.application.port.out.BookingHistoryRepositoryPort;
import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.domain.exception.BookingConflictException;
import com.spaflow.booking.domain.exception.BookingNotFoundException;
import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.domain.model.BookingActorType;
import com.spaflow.booking.domain.model.BookingStatus;
import com.spaflow.booking.support.PostgresConcurrencyTestSupport;
import com.spaflow.shared.application.port.out.ScheduleLockPort;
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
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
@SpringBootTest(properties = "spaflow.booking.expiration.enabled=false")
@Import(MutableClockTestConfiguration.class)
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.AFTER_CLASS
)
class BookingFinalizationIntegrationTest {

    private static final Duration FINALIZATION_BOUNDARY_MARGIN = Duration.ofSeconds(12);

    private static final Duration LOCK_OBSERVATION_TIMEOUT = Duration.ofSeconds(8);

    private static final Duration BOUNDARY_WAIT_TIMEOUT = Duration.ofSeconds(25);

    private static final Duration LOCK_RELEASE_TIMEOUT = Duration.ofSeconds(60);

    private static final Duration FINALIZATION_RESULT_TIMEOUT = Duration.ofSeconds(50);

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

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private MutableClock mutableClock;

    @Autowired
    private ScheduleLockPort scheduleLock;

    @Autowired
    private BookingOccupancyPort occupancy;

    private final UUID finalizationActorId = UUID.randomUUID();

    private UUID tenantId;
    private UUID customerId;
    private UUID professionalId;
    private UUID serviceId;
    private UUID bookingId;

    @BeforeEach
    void setUp() {

        mutableClock.reset();

        tenantId = UUID.randomUUID();
        customerId = UUID.randomUUID();
        professionalId = UUID.randomUUID();
        serviceId = UUID.randomUUID();
        bookingId = UUID.randomUUID();

        insertFixtures();
    }

    @AfterEach
    void cleanUp() {

        mutableClock.reset();

        jdbc.update("DELETE FROM appointment_status_history WHERE tenant_id = ?", tenantId);
        jdbc.update("DELETE FROM appointment_reschedule_history WHERE tenant_id = ?", tenantId);
        jdbc.update("DELETE FROM appointments WHERE tenant_id = ?", tenantId);
        jdbc.update("DELETE FROM professionals WHERE tenant_id = ?", tenantId);
        jdbc.update("DELETE FROM spa_services WHERE tenant_id = ?", tenantId);
        jdbc.update("DELETE FROM service_categories WHERE tenant_id = ?", tenantId);
        jdbc.update("DELETE FROM customers WHERE tenant_id = ?", tenantId);
        jdbc.update("DELETE FROM tenants WHERE id = ?", tenantId);
    }

    private enum FinalizationLockType {

        BOOKING_ROW,

        TENANT_ADVISORY
    }

    @Test
    void shouldRejectCompletionBeforeEnd() {
        insertBooking(Instant.now().plus(2, ChronoUnit.HOURS));
        assertThrows(BookingConflictException.class,
                () -> complete.execute(tenantId, bookingId, finalizationActorId));
        assertStatusAndHistory(BookingStatus.CONFIRMED, 0);
    }

    @Test
    void shouldCompleteAfterEndAndRecordHistoryExactlyOnce() {
        insertBooking(Instant.now().minus(3, ChronoUnit.HOURS));
        assertEquals(BookingStatus.COMPLETED,
                complete.execute(tenantId, bookingId, finalizationActorId).status());
        assertStatusAndHistory(BookingStatus.COMPLETED, 1);
        assertEquals(BookingStatus.CONFIRMED,
                historyRepository.findByBookingId(tenantId, bookingId).getFirst().previousStatus());
        assertEquals(BookingStatus.COMPLETED,
                historyRepository.findByBookingId(tenantId, bookingId).getFirst().newStatus());
        assertThrows(BookingConflictException.class,
                () -> complete.execute(tenantId, bookingId, finalizationActorId));
        assertStatusAndHistory(BookingStatus.COMPLETED, 1);
    }

    @Test
    void shouldRejectNoShowBeforeGracePeriod() {
        insertBooking(Instant.now().minus(5, ChronoUnit.MINUTES));
        assertThrows(BookingConflictException.class,
                () -> noShow.execute(tenantId, bookingId, finalizationActorId));
        assertStatusAndHistory(BookingStatus.CONFIRMED, 0);
    }

    @Test
    void shouldMarkNoShowAfterGracePeriodAndRecordHistoryExactlyOnce() {
        insertBooking(Instant.now().minus(30, ChronoUnit.MINUTES));
        assertEquals(BookingStatus.NO_SHOW,
                noShow.execute(tenantId, bookingId, finalizationActorId).status());
        assertStatusAndHistory(BookingStatus.NO_SHOW, 1);
        assertEquals(BookingStatus.NO_SHOW,
                historyRepository.findByBookingId(tenantId, bookingId).getFirst().newStatus());
        assertThrows(BookingConflictException.class,
                () -> noShow.execute(tenantId, bookingId, finalizationActorId));
        assertStatusAndHistory(BookingStatus.NO_SHOW, 1);
    }

    @Test
    void shouldRejectCompletionUsingCurrentScheduleAfterReschedule() {

        Instant originalStart = Instant.now()
                .minus(3, ChronoUnit.HOURS);

        insertBooking(originalStart);

        moveBookingToFuture();

        Booking before = repository.findById(
                tenantId,
                bookingId
        ).orElseThrow();

        TransactionTemplate transaction =
                new TransactionTemplate(transactionManager);

        transaction.executeWithoutResult(status -> {

            repository.findByIdForUpdate(
                    tenantId,
                    bookingId
            ).orElseThrow();

            assertTrue(
                    repository.completeIfAllowed(
                            tenantId,
                            bookingId
                    ).isEmpty()
            );
        });

        Booking after = repository.findById(
                tenantId,
                bookingId
        ).orElseThrow();

        assertEquals(before, after);

        assertStatusAndHistory(
                BookingStatus.CONFIRMED,
                0
        );
    }

    @Test
    void shouldRejectNoShowUsingCurrentScheduleAfterReschedule() {

        Instant originalStart = Instant.now()
                .minus(30, ChronoUnit.MINUTES);

        insertBooking(originalStart);

        moveBookingToFuture();

        Booking before = repository.findById(
                tenantId,
                bookingId
        ).orElseThrow();

        TransactionTemplate transaction =
                new TransactionTemplate(transactionManager);

        transaction.executeWithoutResult(status -> {

            repository.findByIdForUpdate(
                    tenantId,
                    bookingId
            ).orElseThrow();

            assertTrue(
                    repository.markNoShowIfAllowed(
                            tenantId,
                            bookingId
                    ).isEmpty()
            );
        });

        Booking after = repository.findById(
                tenantId,
                bookingId
        ).orElseThrow();

        assertEquals(before, after);

        assertStatusAndHistory(
                BookingStatus.CONFIRMED,
                0
        );
    }

    @Test
    void shouldRollbackCompletionIfHistoryInsertFails() {

        assertFinalizationHistoryFailureRollback(
                BookingStatus.COMPLETED,
                false
        );
    }

    @Test
    void shouldRejectOtherTenantWithoutChangingBooking() {
        insertBooking(Instant.now().minus(3, ChronoUnit.HOURS));
        assertThrows(BookingNotFoundException.class,
                () -> complete.execute(UUID.randomUUID(), bookingId, finalizationActorId));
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
                    complete.execute(tenantId, bookingId, finalizationActorId);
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

    @Test
    void shouldRejectCompletionWhenJvmClockIsAhead() {

        Instant referenceTime = databaseNow();

        insertBooking(
                referenceTime.minus(
                        5,
                        ChronoUnit.MINUTES
                )
        );

        Booking before = persistedFinalizationBooking();

        Instant simulatedJvmTime = before.end()
                .plus(1, ChronoUnit.HOURS);

        // Para o PostgreSQL, o atendimento ainda
        // não atingiu seu horário de término.
        assertTrue(
                databaseNow().isBefore(before.end())
        );

        // Para a aplicação, o atendimento
        // aparentemente já terminou.
        mutableClock.setInstant(simulatedJvmTime);

        assertTrue(
                mutableClock.instant()
                        .isAfter(before.end())
        );

        assertFinalizationRejectedWithDatabaseClock(
                before,
                BookingStatus.COMPLETED
        );
    }

    @Test
    void shouldAllowCompletionWhenJvmClockIsBehind() {

        Instant referenceTime = databaseNow();

        insertBooking(
                referenceTime.minus(
                        3,
                        ChronoUnit.HOURS
                )
        );

        Booking before = persistedFinalizationBooking();

        Instant simulatedJvmTime = before.end()
                .minus(1, ChronoUnit.HOURS);

        // Para o PostgreSQL, o atendimento
        // já atingiu seu horário de término.
        assertTrue(
                databaseNow().isAfter(before.end())
        );

        // Para a aplicação, o atendimento
        // aparentemente ainda não terminou.
        mutableClock.setInstant(simulatedJvmTime);

        assertTrue(
                mutableClock.instant()
                        .isBefore(before.end())
        );

        assertFinalizationAllowedWithDatabaseClock(
                before,
                BookingStatus.COMPLETED
        );
    }

    @Test
    void shouldRejectNoShowWhenJvmClockIsAhead() {

        Instant referenceTime = databaseNow();

        insertBooking(
                referenceTime.minus(
                        5,
                        ChronoUnit.MINUTES
                )
        );

        Booking before = persistedFinalizationBooking();

        Instant graceBoundary = before.start()
                .plus(15, ChronoUnit.MINUTES);

        Instant simulatedJvmTime = graceBoundary
                .plus(1, ChronoUnit.HOURS);

        Instant currentDatabaseTime = databaseNow();

        // O atendimento começou, mas a tolerância
        // de 15 minutos ainda não terminou.
        assertTrue(
                currentDatabaseTime.isAfter(before.start())
        );

        assertTrue(
                currentDatabaseTime.isBefore(graceBoundary)
        );

        mutableClock.setInstant(simulatedJvmTime);

        assertTrue(
                mutableClock.instant()
                        .isAfter(graceBoundary)
        );

        assertFinalizationRejectedWithDatabaseClock(
                before,
                BookingStatus.NO_SHOW
        );
    }

    @Test
    void shouldAllowNoShowWhenJvmClockIsBehind() {

        Instant referenceTime = databaseNow();

        insertBooking(
                referenceTime.minus(
                        30,
                        ChronoUnit.MINUTES
                )
        );

        Booking before = persistedFinalizationBooking();

        Instant graceBoundary = before.start()
                .plus(15, ChronoUnit.MINUTES);

        Instant simulatedJvmTime = graceBoundary
                .minus(5, ChronoUnit.MINUTES);

        Instant currentDatabaseTime = databaseNow();

        // A tolerância terminou, mas o horário
        // previsto de término ainda não foi atingido.
        assertTrue(
                currentDatabaseTime.isAfter(graceBoundary)
        );

        assertTrue(
                currentDatabaseTime.isBefore(before.end())
        );

        mutableClock.setInstant(simulatedJvmTime);

        // O relógio simulado permanece dentro
        // do período de tolerância.
        assertTrue(
                mutableClock.instant()
                        .isAfter(before.start())
        );

        assertTrue(
                mutableClock.instant()
                        .isBefore(graceBoundary)
        );

        assertFinalizationAllowedWithDatabaseClock(
                before,
                BookingStatus.NO_SHOW
        );
    }

    @Test
    void shouldCompleteAfterEndWhileWaitingForBookingRowLock()
            throws Exception {

        assertFinalizationAcrossTemporalBoundary(
                BookingStatus.COMPLETED,
                FinalizationLockType.BOOKING_ROW
        );
    }

    @Test
    void shouldMarkNoShowAfterGraceWhileWaitingForBookingRowLock()
            throws Exception {

        assertFinalizationAcrossTemporalBoundary(
                BookingStatus.NO_SHOW,
                FinalizationLockType.BOOKING_ROW
        );
    }

    @Test
    void shouldCompleteAfterEndWhileWaitingForTenantAdvisoryLock()
            throws Exception {

        assertFinalizationAcrossTemporalBoundary(
                BookingStatus.COMPLETED,
                FinalizationLockType.TENANT_ADVISORY
        );
    }

    @Test
    void shouldMarkNoShowAfterGraceWhileWaitingForTenantAdvisoryLock()
            throws Exception {

        assertFinalizationAcrossTemporalBoundary(
                BookingStatus.NO_SHOW,
                FinalizationLockType.TENANT_ADVISORY
        );
    }

    @Test
    void shouldRollbackNoShowIfHistoryInsertFails() {

        assertFinalizationHistoryFailureRollback(
                BookingStatus.NO_SHOW,
                false
        );
    }

    @Test
    void shouldAllowCompletionRetryAfterHistoryInsertFailure() {

        assertFinalizationHistoryFailureRollback(
                BookingStatus.COMPLETED,
                true
        );
    }

    @Test
    void shouldAllowNoShowRetryAfterHistoryInsertFailure() {

        assertFinalizationHistoryFailureRollback(
                BookingStatus.NO_SHOW,
                true
        );
    }

    private void assertStatusAndHistory(
            BookingStatus status,
            int historyCount
    ) {

        Booking persisted = repository.findById(
                tenantId,
                bookingId
        ).orElseThrow();

        assertEquals(
                status,
                persisted.status()
        );

        var history = historyRepository.findByBookingId(
                tenantId,
                bookingId
        );

        assertEquals(
                historyCount,
                history.size()
        );

        if (historyCount == 1
                && (status == BookingStatus.COMPLETED
                || status == BookingStatus.NO_SHOW)) {

            var transition = history.getFirst();

            assertEquals(
                    tenantId,
                    transition.tenantId()
            );

            assertEquals(
                    bookingId,
                    transition.bookingId()
            );

            assertEquals(
                    BookingStatus.CONFIRMED,
                    transition.previousStatus()
            );

            assertEquals(
                    status,
                    transition.newStatus()
            );

            assertEquals(
                    BookingActorType.ADMIN_USER,
                    transition.actorType()
            );

            assertEquals(
                    finalizationActorId,
                    transition.changedBy()
            );

            assertNull(
                    transition.actorCustomerId()
            );

            assertNull(
                    transition.reason()
            );

            assertEquals(
                    persisted.updatedAt(),
                    transition.changedAt()
            );

            assertEquals(
                    0,
                    transition.changedAt().getNano() % 1_000
            );

            assertEquals(
                    0L,
                    persisted.scheduleRevision()
            );

            Instant allowedAt =
                    status == BookingStatus.COMPLETED
                            ? persisted.end()
                            : persisted.start()
                            .plus(15, ChronoUnit.MINUTES);

            assertFalse(
                    transition.changedAt().isBefore(allowedAt)
            );
        }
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

    private Instant databaseNow() {

        return jdbc.queryForObject(
                "SELECT clock_timestamp()",
                java.time.OffsetDateTime.class
        ).toInstant();
    }

    private Booking persistedFinalizationBooking() {

        return repository.findById(
                tenantId,
                bookingId
        ).orElseThrow();
    }

    private Booking executeFinalization(
            BookingStatus targetStatus
    ) {

        return switch (targetStatus) {

            case COMPLETED -> complete.execute(
                    tenantId,
                    bookingId,
                    finalizationActorId
            );

            case NO_SHOW -> noShow.execute(
                    tenantId,
                    bookingId,
                    finalizationActorId
            );

            default -> throw new IllegalArgumentException(
                    "Status de finalização inválido: "
                            + targetStatus
            );
        };
    }

    private Instant finalizationBoundary(
            Booking booking,
            BookingStatus targetStatus
    ) {

        return switch (targetStatus) {

            case COMPLETED -> booking.end();

            case NO_SHOW -> booking.start()
                    .plus(15, ChronoUnit.MINUTES);

            default -> throw new IllegalArgumentException(
                    "Status de finalização inválido: "
                            + targetStatus
            );
        };
    }

    private void assertFinalizationAllowedWithDatabaseClock(
            Booking before,
            BookingStatus targetStatus
    ) {

        var historyBefore = List.copyOf(
                historyRepository.findByBookingId(
                        tenantId,
                        bookingId
                )
        );

        assertTrue(historyBefore.isEmpty());

        Instant simulatedJvmTime = mutableClock.instant();

        Instant boundary = finalizationBoundary(
                before,
                targetStatus
        );

        try {

            Instant lowerBound = databaseNow();

            assertFalse(
                    lowerBound.isBefore(boundary)
            );

            assertTrue(
                    simulatedJvmTime.isBefore(boundary)
            );

            Booking result = executeFinalization(
                    targetStatus
            );

            Instant upperBound = databaseNow();

            Booking after = persistedFinalizationBooking();

            assertEquals(targetStatus, result.status());

            assertEquals(after, result);

            // Somente status e updatedAt podem mudar.
            assertThat(after)
                    .usingRecursiveComparison()
                    .ignoringFields(
                            "status",
                            "updatedAt"
                    )
                    .isEqualTo(before);

            // O timestamp precisa pertencer ao
            // intervalo real de execução no banco.
            assertFalse(
                    after.updatedAt().isBefore(lowerBound)
            );

            assertFalse(
                    after.updatedAt().isAfter(upperBound)
            );

            assertFalse(
                    after.updatedAt().isBefore(boundary)
            );

            // O relógio simulado não pode determinar
            // o timestamp da transição.
            assertNotEquals(
                    simulatedJvmTime,
                    after.updatedAt()
            );

            assertEquals(
                    0,
                    after.updatedAt().getNano() % 1_000
            );

            assertEquals(
                    before.scheduleRevision(),
                    after.scheduleRevision()
            );

            assertEquals(
                    before.occupiedStart(),
                    after.occupiedStart()
            );

            assertEquals(
                    before.occupiedEnd(),
                    after.occupiedEnd()
            );

            var historyAfter =
                    historyRepository.findByBookingId(
                            tenantId,
                            bookingId
                    );

            assertEquals(
                    historyBefore.size() + 1,
                    historyAfter.size()
            );

            assertTrue(
                    historyAfter.containsAll(historyBefore)
            );

            var transition = historyAfter.getFirst();

            assertEquals(
                    after.updatedAt(),
                    transition.changedAt()
            );

            // Reutiliza todas as verificações de
            // auditoria implementadas na etapa D.4.
            assertStatusAndHistory(
                    targetStatus,
                    1
            );

        } finally {

            mutableClock.reset();
        }
    }

    private void assertFinalizationRejectedWithDatabaseClock(
            Booking before,
            BookingStatus targetStatus
    ) {

        var historyBefore = List.copyOf(
                historyRepository.findByBookingId(
                        tenantId,
                        bookingId
                )
        );

        assertTrue(historyBefore.isEmpty());

        Instant boundary = finalizationBoundary(
                before,
                targetStatus
        );

        try {

            assertTrue(
                    databaseNow().isBefore(boundary)
            );

            assertTrue(
                    mutableClock.instant()
                            .isAfter(boundary)
            );

            BookingConflictException exception =
                    assertThrows(
                            BookingConflictException.class,
                            () -> executeFinalization(
                                    targetStatus
                            )
                    );

            String expectedMessage =
                    targetStatus == BookingStatus.COMPLETED

                            ? "O atendimento só pode ser concluído após seu horário de término."

                            : "A ausência só pode ser registrada 15 minutos após o início do atendimento.";

            assertEquals(
                    expectedMessage,
                    exception.getMessage()
            );

            // Confirma que a fronteira não foi
            // ultrapassada durante a execução.
            assertTrue(
                    databaseNow().isBefore(boundary)
            );

            Booking after = persistedFinalizationBooking();

            // Nenhum campo pode ser alterado
            // quando a operação é rejeitada.
            assertEquals(before, after);

            assertEquals(
                    BookingStatus.CONFIRMED,
                    after.status()
            );

            assertEquals(
                    before.updatedAt(),
                    after.updatedAt()
            );

            assertEquals(
                    before.scheduleRevision(),
                    after.scheduleRevision()
            );

            assertEquals(
                    before.expiresAt(),
                    after.expiresAt()
            );

            assertEquals(
                    historyBefore,
                    historyRepository.findByBookingId(
                            tenantId,
                            bookingId
                    )
            );

            assertStatusAndHistory(
                    BookingStatus.CONFIRMED,
                    0
            );

        } finally {

            mutableClock.reset();
        }
    }

    private Booking prepareFinalizationNearBoundary(
            BookingStatus targetStatus
    ) {

        Instant expectedBoundary = databaseNow()
                .plus(FINALIZATION_BOUNDARY_MARGIN);

        Instant appointmentStart = switch (targetStatus) {

            case COMPLETED -> expectedBoundary.minus(
                    75,
                    ChronoUnit.MINUTES
            );

            case NO_SHOW -> expectedBoundary.minus(
                    15,
                    ChronoUnit.MINUTES
            );

            default -> throw new IllegalArgumentException(
                    "Status de finalização inválido: "
                            + targetStatus
            );
        };

        insertBooking(appointmentStart);

        Booking booking = persistedFinalizationBooking();

        assertEquals(
                BookingStatus.CONFIRMED,
                booking.status()
        );

        assertTrue(
                databaseNow().isBefore(
                        finalizationBoundary(
                                booking,
                                targetStatus
                        )
                )
        );

        assertStatusAndHistory(
                BookingStatus.CONFIRMED,
                0
        );

        return booking;
    }

    private void acquireFinalizationTestLock(
            FinalizationLockType lockType
    ) {

        switch (lockType) {

            case BOOKING_ROW -> {

                Booking lockedBooking =
                        repository.findByIdForUpdate(
                                tenantId,
                                bookingId
                        ).orElseThrow();

                assertEquals(
                        BookingStatus.CONFIRMED,
                        lockedBooking.status()
                );
            }

            case TENANT_ADVISORY -> scheduleLock.acquire(tenantId);
        }
    }

    private void awaitFinalizationDatabaseBoundary(
            Instant boundary
    ) throws InterruptedException {

        long deadline = System.nanoTime()
                + BOUNDARY_WAIT_TIMEOUT.toNanos();

        while (true) {

            Instant currentDatabaseTime = databaseNow();

            if (!currentDatabaseTime.isBefore(boundary)) {

                return;
            }

            if (System.nanoTime() - deadline >= 0) {

                throw new AssertionError(
                        "Timeout aguardando a fronteira temporal "
                                + "de finalização. Boundary: "
                                + boundary
                                + ", horário do PostgreSQL: "
                                + currentDatabaseTime
                );
            }

            Thread.sleep(50);
        }
    }

    private Booking executeFinalizationAfterRealLock(
            BookingStatus targetStatus,
            FinalizationLockType lockType,
            Instant boundary
    ) throws Exception {

        TransactionTemplate transaction =
                new TransactionTemplate(transactionManager);

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        CompletableFuture<Integer> blockingPid =
                new CompletableFuture<>();

        CountDownLatch releaseLock =
                new CountDownLatch(1);

        Future<?> blocker = executor.submit(() -> {

            try {

                transaction.executeWithoutResult(status -> {

                    acquireFinalizationTestLock(lockType);

                    int pid =
                            PostgresConcurrencyTestSupport
                                    .currentBackendPid(jdbc);

                    blockingPid.complete(pid);

                    PostgresConcurrencyTestSupport.awaitLatch(
                            releaseLock,
                            LOCK_RELEASE_TIMEOUT
                    );
                });

            } catch (RuntimeException | Error exception) {

                blockingPid.completeExceptionally(exception);

                throw exception;
            }
        });

        try {

            int pid = blockingPid.get(
                    LOCK_OBSERVATION_TIMEOUT.toSeconds(),
                    TimeUnit.SECONDS
            );

            // O bloqueio precisa existir antes
            // da fronteira temporal.
            assertTrue(
                    databaseNow().isBefore(boundary),
                    "A fronteira foi atingida antes da operação concorrente."
            );

            Future<Booking> finalization =
                    executor.submit(
                            () -> executeFinalization(
                                    targetStatus
                            )
                    );

            // Confirma o bloqueio real no PostgreSQL.
            PostgresConcurrencyTestSupport.awaitBlockedSessions(
                    jdbc,
                    pid,
                    1,
                    LOCK_OBSERVATION_TIMEOUT
            );

            assertFalse(
                    finalization.isDone(),
                    "A finalização não deveria terminar enquanto o lock está ativo."
            );

            // Garante que a operação começou a aguardar
            // antes de atingir o horário permitido.
            assertTrue(
                    databaseNow().isBefore(boundary),
                    "A operação não foi observada aguardando antes da fronteira."
            );

            // Aguarda o PostgreSQL atingir o horário permitido.
            awaitFinalizationDatabaseBoundary(boundary);

            // A transação bloqueadora ainda deve estar ativa.
            assertFalse(
                    blocker.isDone(),
                    "A transação bloqueadora terminou antes da liberação."
            );

            assertFalse(
                    finalization.isDone(),
                    "A finalização terminou antes da liberação do lock."
            );

            // Confirma novamente o bloqueio após
            // a passagem da fronteira temporal.
            PostgresConcurrencyTestSupport.awaitBlockedSessions(
                    jdbc,
                    pid,
                    1,
                    LOCK_OBSERVATION_TIMEOUT
            );

            assertFalse(
                    databaseNow().isBefore(boundary)
            );

            // Libera a primeira transação.
            releaseLock.countDown();

            blocker.get(
                    FINALIZATION_RESULT_TIMEOUT.toSeconds(),
                    TimeUnit.SECONDS
            );

            // A segunda transação deve consultar
            // o horário atualizado e finalizar.
            return finalization.get(
                    FINALIZATION_RESULT_TIMEOUT.toSeconds(),
                    TimeUnit.SECONDS
            );

        } finally {

            releaseLock.countDown();

            executor.shutdown();

            if (!executor.awaitTermination(
                    30,
                    TimeUnit.SECONDS
            )) {

                executor.shutdownNow();

                if (!executor.awaitTermination(
                        10,
                        TimeUnit.SECONDS
                )) {

                    throw new AssertionError(
                            "As threads de finalização não terminaram."
                    );
                }
            }
        }
    }

    private void assertFinalizationAcrossTemporalBoundary(
            BookingStatus targetStatus,
            FinalizationLockType lockType
    ) throws Exception {

        Booking before = prepareFinalizationNearBoundary(
                targetStatus
        );

        Instant boundary = finalizationBoundary(
                before,
                targetStatus
        );

        var historyBefore = List.copyOf(
                historyRepository.findByBookingId(
                        tenantId,
                        bookingId
                )
        );

        assertTrue(historyBefore.isEmpty());

        Instant lowerBound = databaseNow();

        assertTrue(
                lowerBound.isBefore(boundary)
        );

        // Mantém o relógio injetado na JVM antes
        // da fronteira durante toda a execução.
        mutableClock.setInstant(
                boundary.minusSeconds(60)
        );

        try {

            Booking result = executeFinalizationAfterRealLock(
                    targetStatus,
                    lockType,
                    boundary
            );

            Instant upperBound = databaseNow();

            Booking after = persistedFinalizationBooking();

            assertEquals(
                    targetStatus,
                    result.status()
            );

            assertEquals(
                    after,
                    result
            );

            // O relógio da aplicação continua
            // a indicar que a operação seria prematura.
            assertTrue(
                    mutableClock.instant().isBefore(boundary)
            );

            // A decisão precisa de utilizar o horário
            // atualizado do PostgreSQL.
            assertFalse(
                    after.updatedAt().isBefore(boundary)
            );

            assertFalse(
                    after.updatedAt().isBefore(lowerBound)
            );

            assertFalse(
                    after.updatedAt().isAfter(upperBound)
            );

            assertNotEquals(
                    mutableClock.instant(),
                    after.updatedAt()
            );

            assertEquals(
                    0,
                    after.updatedAt().getNano() % 1_000
            );

            // Preserva os demais campos.
            assertThat(after)
                    .usingRecursiveComparison()
                    .ignoringFields(
                            "status",
                            "updatedAt"
                    )
                    .isEqualTo(before);

            assertEquals(
                    before.scheduleRevision(),
                    after.scheduleRevision()
            );

            assertEquals(
                    before.occupiedStart(),
                    after.occupiedStart()
            );

            assertEquals(
                    before.occupiedEnd(),
                    after.occupiedEnd()
            );

            var historyAfter =
                    historyRepository.findByBookingId(
                            tenantId,
                            bookingId
                    );

            assertEquals(
                    historyBefore.size() + 1,
                    historyAfter.size()
            );

            var transition = historyAfter.getFirst();

            assertEquals(
                    BookingStatus.CONFIRMED,
                    transition.previousStatus()
            );

            assertEquals(
                    targetStatus,
                    transition.newStatus()
            );

            assertEquals(
                    BookingActorType.ADMIN_USER,
                    transition.actorType()
            );

            assertEquals(
                    finalizationActorId,
                    transition.changedBy()
            );

            assertEquals(
                    after.updatedAt(),
                    transition.changedAt()
            );

            assertFalse(
                    transition.changedAt().isBefore(boundary)
            );

            assertStatusAndHistory(
                    targetStatus,
                    1
            );

        } finally {

            mutableClock.reset();
        }
    }

    private Booking prepareFinalizationRollbackBooking(
            BookingStatus targetStatus
    ) {

        Instant referenceTime = databaseNow();

        Instant start = switch (targetStatus) {

            case COMPLETED -> referenceTime.minus(
                    90,
                    ChronoUnit.MINUTES
            );

            case NO_SHOW -> referenceTime.minus(
                    30,
                    ChronoUnit.MINUTES
            );

            default -> throw new IllegalArgumentException(
                    "Status de finalização inválido: "
                            + targetStatus
            );
        };

        insertBooking(start);

        Booking original = persistedFinalizationBooking();

        int updatedRows = jdbc.update(
                """
                        UPDATE appointments
                           SET buffer_before_minutes_snapshot = 15,
                               buffer_after_minutes_snapshot = 120,
                               occupied_start_at = ?,
                               occupied_end_at = ?,
                               customer_message = ?
                         WHERE tenant_id = ?
                           AND id = ?
                        """,
                Timestamp.from(
                        original.start().minus(
                                15,
                                ChronoUnit.MINUTES
                        )
                ),
                Timestamp.from(
                        original.end().plus(
                                120,
                                ChronoUnit.MINUTES
                        )
                ),
                "Agendamento utilizado no teste de rollback.",
                tenantId,
                bookingId
        );

        assertEquals(1, updatedRows);

        Booking prepared = persistedFinalizationBooking();

        assertEquals(
                BookingStatus.CONFIRMED,
                prepared.status()
        );

        assertEquals(
                75,
                prepared.durationMinutesSnapshot()
        );

        assertEquals(
                15,
                prepared.bufferBeforeMinutesSnapshot()
        );

        assertEquals(
                120,
                prepared.bufferAfterMinutesSnapshot()
        );

        assertEquals(
                prepared.start().minus(
                        15,
                        ChronoUnit.MINUTES
                ),
                prepared.occupiedStart()
        );

        assertEquals(
                prepared.end().plus(
                        120,
                        ChronoUnit.MINUTES
                ),
                prepared.occupiedEnd()
        );

        assertFalse(
                databaseNow().isBefore(
                        finalizationBoundary(
                                prepared,
                                targetStatus
                        )
                )
        );

        assertTrue(
                prepared.occupiedEnd().isAfter(
                        databaseNow()
                )
        );

        return prepared;
    }

    private String installFinalizationHistoryFailure(
            BookingStatus targetStatus
    ) {

        if (targetStatus != BookingStatus.COMPLETED
                && targetStatus != BookingStatus.NO_SHOW) {

            throw new IllegalArgumentException(
                    "Status de finalização inválido."
            );
        }

        String constraintName =
                "ck_test_finalization_"
                        + UUID.randomUUID()
                        .toString()
                        .replace("-", "");

        jdbc.execute(
                """
                        ALTER TABLE appointment_status_history
                        ADD CONSTRAINT %s
                        CHECK (
                            NOT (
                                tenant_id = '%s'::uuid
                                AND appointment_id = '%s'::uuid
                                AND new_status = '%s'
                            )
                        )
                        NOT VALID
                        """.formatted(
                        constraintName,
                        tenantId,
                        bookingId,
                        targetStatus.name()
                )
        );

        return constraintName;
    }

    private void removeFinalizationHistoryFailure(
            String constraintName
    ) {

        jdbc.execute(
                """
                        ALTER TABLE appointment_status_history
                        DROP CONSTRAINT IF EXISTS %s
                        """.formatted(constraintName)
        );
    }

    private void assertFinalizationHistoryConstraintViolation(
            Throwable exception,
            String constraintName
    ) {

        Throwable current = exception;

        while (current != null) {

            if (current instanceof SQLException sqlException
                    && "23514".equals(
                    sqlException.getSQLState()
            )) {

                assertNotNull(
                        sqlException.getMessage()
                );

                assertTrue(
                        sqlException.getMessage()
                                .contains(constraintName),
                        "A violação não corresponde à "
                                + "constraint de histórico esperada."
                );

                return;
            }

            current = current.getCause();
        }

        fail(
                "Era esperada uma violação CHECK "
                        + "do PostgreSQL com SQLSTATE 23514.",
                exception
        );
    }

    private void assertFinalizationRollbackOccupancy(
            Booking booking,
            boolean expectedOccupied
    ) {

        var physical = occupancy.findPhysicalOccupiedIntervals(
                booking.tenantId(),
                booking.professionalId(),
                booking.occupiedStart(),
                booking.occupiedEnd(),
                null
        );

        var logical = occupancy.findOccupiedIntervals(
                booking.tenantId(),
                booking.professionalId(),
                booking.occupiedStart(),
                booking.occupiedEnd()
        );

        if (expectedOccupied) {

            var expected =
                    new com.spaflow.availability.domain.model.OccupiedInterval(
                            booking.occupiedStart(),
                            booking.occupiedEnd()
                    );

            assertThat(physical)
                    .containsExactly(expected);

            assertThat(logical)
                    .containsExactly(expected);

        } else {

            assertThat(physical)
                    .isEmpty();

            assertThat(logical)
                    .isEmpty();
        }
    }

    private void assertFinalizationLocksReleased(
            Booking expectedBooking
    ) {

        TransactionTemplate transaction =
                new TransactionTemplate(
                        transactionManager
                );

        transaction.setTimeout(10);

        transaction.executeWithoutResult(status -> {

            jdbc.execute(
                    "SET LOCAL lock_timeout = '3s'"
            );

            jdbc.execute(
                    "SET LOCAL statement_timeout = '5s'"
            );

            // Mantém a ordem oficial de aquisição.
            scheduleLock.acquire(
                    expectedBooking.tenantId()
            );

            Booking locked = repository.findByIdForUpdate(
                    expectedBooking.tenantId(),
                    expectedBooking.id()
            ).orElseThrow();

            assertEquals(
                    expectedBooking,
                    locked
            );
        });
    }

    private void assertFinalizationHistoryFailureRollback(
            BookingStatus targetStatus,
            boolean retryAfterFailure
    ) {

        // =====================================================
        // 1. PREPARAÇÃO
        // =====================================================

        Booking before =
                prepareFinalizationRollbackBooking(
                        targetStatus
                );

        var historyBefore = List.copyOf(
                historyRepository.findByBookingId(
                        tenantId,
                        bookingId
                )
        );

        assertTrue(
                historyBefore.isEmpty()
        );

        assertStatusAndHistory(
                BookingStatus.CONFIRMED,
                0
        );

        assertFinalizationRollbackOccupancy(
                before,
                true
        );

        // =====================================================
        // 2. INSTALAÇÃO DA FALHA REAL NO POSTGRESQL
        // =====================================================

        String constraintName =
                installFinalizationHistoryFailure(
                        targetStatus
                );

        try {

            // =================================================
            // 3. EXECUÇÃO DA FINALIZAÇÃO COM FALHA
            // =================================================

            DataIntegrityViolationException exception =
                    assertThrows(
                            DataIntegrityViolationException.class,
                            () -> executeFinalization(
                                    targetStatus
                            )
                    );

            assertFinalizationHistoryConstraintViolation(
                    exception,
                    constraintName
            );

            // =================================================
            // 4. VALIDAÇÃO DO ROLLBACK INTEGRAL
            // =================================================

            Booking afterFailure =
                    persistedFinalizationBooking();

            // Todos os atributos precisam ser restaurados.
            assertThat(afterFailure)
                    .usingRecursiveComparison()
                    .isEqualTo(before);

            assertEquals(
                    BookingStatus.CONFIRMED,
                    afterFailure.status()
            );

            assertEquals(
                    before.updatedAt(),
                    afterFailure.updatedAt()
            );

            assertEquals(
                    before.scheduleRevision(),
                    afterFailure.scheduleRevision()
            );

            assertEquals(
                    before.occupiedStart(),
                    afterFailure.occupiedStart()
            );

            assertEquals(
                    before.occupiedEnd(),
                    afterFailure.occupiedEnd()
            );

            // Nenhum histórico parcial pode permanecer.
            assertEquals(
                    historyBefore,
                    historyRepository.findByBookingId(
                            tenantId,
                            bookingId
                    )
            );

            assertStatusAndHistory(
                    BookingStatus.CONFIRMED,
                    0
            );

            // O horário continua ocupado após o rollback.
            assertFinalizationRollbackOccupancy(
                    before,
                    true
            );

            // A transação anterior precisa ter liberado
            // os bloqueios de linha e de agenda.
            assertFinalizationLocksReleased(
                    before
            );

        } finally {

            // =================================================
            // 5. REMOÇÃO DA FALHA ARTIFICIAL
            // =================================================

            removeFinalizationHistoryFailure(
                    constraintName
            );
        }

        if (!retryAfterFailure) {
            return;
        }

        // =====================================================
        // 6. NOVA TENTATIVA APÓS O ROLLBACK
        // =====================================================

        Instant lowerBound = databaseNow();

        Booking result = executeFinalization(
                targetStatus
        );

        Instant upperBound = databaseNow();

        Booking afterRetry =
                persistedFinalizationBooking();

        assertEquals(
                targetStatus,
                result.status()
        );

        assertEquals(
                afterRetry,
                result
        );

        // Somente status e updatedAt podem mudar.
        assertThat(afterRetry)
                .usingRecursiveComparison()
                .ignoringFields(
                        "status",
                        "updatedAt"
                )
                .isEqualTo(before);

        assertFalse(
                afterRetry.updatedAt().isBefore(
                        lowerBound
                )
        );

        assertFalse(
                afterRetry.updatedAt().isAfter(
                        upperBound
                )
        );

        assertFalse(
                afterRetry.updatedAt().isBefore(
                        finalizationBoundary(
                                before,
                                targetStatus
                        )
                )
        );

        // =====================================================
        // 7. VALIDAÇÃO DO HISTÓRICO APÓS A RECUPERAÇÃO
        // =====================================================

        assertStatusAndHistory(
                targetStatus,
                1
        );

        var historyAfter =
                historyRepository.findByBookingId(
                        tenantId,
                        bookingId
                );

        assertEquals(
                historyBefore.size() + 1,
                historyAfter.size()
        );

        var transition = historyAfter.getFirst();

        assertEquals(
                BookingStatus.CONFIRMED,
                transition.previousStatus()
        );

        assertEquals(
                targetStatus,
                transition.newStatus()
        );

        assertEquals(
                BookingActorType.ADMIN_USER,
                transition.actorType()
        );

        assertEquals(
                finalizationActorId,
                transition.changedBy()
        );

        assertEquals(
                afterRetry.updatedAt(),
                transition.changedAt()
        );

        // =====================================================
        // 8. VALIDAÇÃO DA OCUPAÇÃO APÓS A RECUPERAÇÃO
        // =====================================================

        assertFinalizationRollbackOccupancy(
                afterRetry,
                targetStatus == BookingStatus.COMPLETED
        );

        assertFinalizationLocksReleased(
                afterRetry
        );

        // =====================================================
        // 9. PROTEÇÃO CONTRA FINALIZAÇÃO DUPLICADA
        // =====================================================

        assertThrows(
                BookingConflictException.class,
                () -> executeFinalization(
                        targetStatus
                )
        );

        assertEquals(
                afterRetry,
                persistedFinalizationBooking()
        );

        assertEquals(
                historyAfter,
                historyRepository.findByBookingId(
                        tenantId,
                        bookingId
                )
        );

        assertStatusAndHistory(
                targetStatus,
                1
        );

        assertFinalizationRollbackOccupancy(
                afterRetry,
                targetStatus == BookingStatus.COMPLETED
        );
    }
}
