package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.application.port.out.BookingRescheduleHistoryRepositoryPort;
import com.spaflow.booking.domain.exception.BookingConflictException;
import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.domain.model.BookingActorType;
import com.spaflow.booking.domain.model.BookingRescheduleHistory;
import com.spaflow.booking.domain.model.BookingStatus;
import com.spaflow.booking.support.PostgresConcurrencyTestSupport;
import com.spaflow.booking.support.ScheduleConcurrencyTestSupport;
import com.spaflow.shared.application.port.out.ScheduleLockPort;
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
import java.sql.Time;
import java.sql.Timestamp;
import java.time.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
@SpringBootTest(properties = "spaflow.booking.expiration.enabled=false")
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.AFTER_CLASS
)
class RescheduleBookingConcurrencyIntegrationTest {

    private static final Duration LOCK_OBSERVATION_TIMEOUT = Duration.ofSeconds(8);

    private static final Duration LOCK_RELEASE_TIMEOUT = Duration.ofSeconds(40);

    private static final Duration CONCURRENT_RESULT_TIMEOUT = Duration.ofSeconds(50);

    private static final String ADMIN_RESCHEDULE_REASON = "Reagendamento administrativo concorrente";

    private final List<UUID> concurrencyAdministrators = new ArrayList<>();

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
    private RescheduleBookingUseCase rescheduleBooking;

    @Autowired
    private BookingRepositoryPort bookingRepository;

    @Autowired
    private ScheduleLockPort scheduleLock;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private CancelBookingUseCase cancelBooking;

    @Autowired
    private ConfirmBookingUseCase confirmBooking;

    @Autowired
    private BookingRescheduleHistoryRepositoryPort rescheduleHistoryRepository;

    private final List<UUID> tenants = new ArrayList<>();
    private UUID tenantId;
    private UUID customerId;
    private UUID professionalId;
    private UUID serviceId;
    private UUID changedBy;
    private Instant requestedStart;
    private UUID bookingId;

    @BeforeEach
    void setUp() {
        tenantId = UUID.randomUUID();
        customerId = UUID.randomUUID();
        professionalId = UUID.randomUUID();
        serviceId = UUID.randomUUID();
        changedBy = UUID.randomUUID();
        LocalDate date = LocalDate.now(ZoneId.of("America/Sao_Paulo")).plusDays(7);
        requestedStart = date.atTime(14, 0).atZone(ZoneId.of("America/Sao_Paulo")).toInstant();
        insertFixtures(tenantId, customerId, professionalId, serviceId, date);
        bookingId = createBooking.execute(tenantId, customerId, professionalId, serviceId,
                requestedStart, "Reserva original", null).id();
    }

    @AfterEach
    void cleanUp() {

        for (UUID tenant : tenants) {

            jdbc.update(
                    "DELETE FROM booking_policy_override_audit WHERE tenant_id = ?",
                    tenant
            );

            jdbc.update(
                    "DELETE FROM appointment_status_history WHERE tenant_id = ?",
                    tenant
            );

            jdbc.update(
                    "DELETE FROM appointment_reschedule_history WHERE tenant_id = ?",
                    tenant
            );

            jdbc.update(
                    "DELETE FROM appointments WHERE tenant_id = ?",
                    tenant
            );

            jdbc.update(
                    "DELETE FROM availability_blocks WHERE tenant_id = ?",
                    tenant
            );

            jdbc.update(
                    "DELETE FROM availability_weekly_hours WHERE tenant_id = ?",
                    tenant
            );

            jdbc.update(
                    "DELETE FROM professional_services WHERE tenant_id = ?",
                    tenant
            );

            jdbc.update(
                    "DELETE FROM professionals WHERE tenant_id = ?",
                    tenant
            );

            jdbc.update(
                    "DELETE FROM spa_services WHERE tenant_id = ?",
                    tenant
            );

            jdbc.update(
                    "DELETE FROM service_categories WHERE tenant_id = ?",
                    tenant
            );

            jdbc.update(
                    "DELETE FROM customers WHERE tenant_id = ?",
                    tenant
            );

            jdbc.update(
                    "DELETE FROM access_user_overrides WHERE tenant_id = ?",
                    tenant
            );

            jdbc.update(
                    "DELETE FROM tenant_memberships WHERE tenant_id = ?",
                    tenant
            );

            jdbc.update(
                    "DELETE FROM tenant_settings WHERE tenant_id = ?",
                    tenant
            );

            jdbc.update(
                    "DELETE FROM tenants WHERE id = ?",
                    tenant
            );
        }

        for (UUID administrator : concurrencyAdministrators) {

            jdbc.update(
                    "DELETE FROM users WHERE id = ?",
                    administrator
            );
        }

        tenants.clear();

        concurrencyAdministrators.clear();
    }

    @Test
    void shouldRescheduleAndWriteExactlyOneHistory() {
        Instant target = requestedStart.plusSeconds(3600);
        Booking result = rescheduleBooking.execute(tenantId, bookingId, target,
                changedBy, "Solicitacao do cliente");
        assertEquals(target, result.start());
        assertEquals(target, persisted().start());
        assertEquals(1, count("appointment_reschedule_history", tenantId));
        assertEquals(1, count("appointment_status_history", tenantId));
    }

    @Test
    void shouldRejectOccupiedTargetWithoutChangingScheduleOrHistory() {
        Instant target = requestedStart.plusSeconds(3600);
        createBooking.execute(tenantId, customerId, professionalId, serviceId,
                target, null, null);
        assertThrows(BookingConflictException.class,
                () -> rescheduleBooking.execute(tenantId, bookingId, target, changedBy, "Conflito"));
        assertEquals(requestedStart, persisted().start());
        assertEquals(0, count("appointment_reschedule_history", tenantId));
    }

    @Test
    void staleCompareAndSwapMustNotOverwriteNewSchedule() {
        Booking before = persisted();
        Instant firstTarget = requestedStart.plusSeconds(3600);
        Instant staleTarget = requestedStart.plusSeconds(7200);
        rescheduleBooking.execute(tenantId, bookingId, firstTarget, changedBy, "Primeira alteracao");

        boolean staleWrite = bookingRepository.updateScheduleIfCurrent(
                tenantId,
                bookingId,
                before.status(),
                before.start(),
                before.updatedAt(),
                before.scheduleRevision(),
                staleTarget,
                staleTarget.plusSeconds(3600),
                staleTarget,
                staleTarget.plusSeconds(3600),
                Instant.now());

        assertFalse(staleWrite);
        assertEquals(firstTarget, persisted().start());
        assertEquals(1, count("appointment_reschedule_history", tenantId));
    }

    @Test
    void concurrentReschedulesMustHaveOneWinnerAndOneHistory()
            throws Exception {

        Instant targetA = requestedStart.plusSeconds(3600);

        Instant targetB = requestedStart.plusSeconds(7200);

        Booking original = persisted();

        var results =
                ScheduleConcurrencyTestSupport.executeCompetingOperations(
                        tenantId,
                        scheduleLock,
                        transactionManager,
                        jdbc,
                        () -> attemptReschedule(targetA),
                        () -> attemptReschedule(targetB)
                );

        Instant outcomeA = results.first();

        Instant outcomeB = results.second();

        assertTrue(
                (outcomeA != null) ^ (outcomeB != null),
                "Somente um reagendamento concorrente pode vencer."
        );

        Instant winningStart = outcomeA != null
                ? outcomeA
                : outcomeB;

        Booking persisted = persisted();

        assertAll(
                () -> assertEquals(
                        winningStart,
                        persisted.start()
                ),
                () -> assertEquals(
                        original.scheduleRevision() + 1,
                        persisted.scheduleRevision()
                ),
                () -> assertEquals(
                        original.status(),
                        persisted.status()
                ),
                () -> assertEquals(
                        original.durationMinutesSnapshot(),
                        persisted.durationMinutesSnapshot()
                ),
                () -> assertEquals(
                        original.customerId(),
                        persisted.customerId()
                ),
                () -> assertEquals(
                        original.professionalId(),
                        persisted.professionalId()
                ),
                () -> assertEquals(
                        original.serviceId(),
                        persisted.serviceId()
                )
        );

        assertEquals(
                1,
                count("appointment_reschedule_history", tenantId),
                "Somente um histórico de reagendamento deve existir."
        );

        assertEquals(
                1,
                count("appointments", tenantId)
        );

        assertEquals(
                1,
                count("appointment_status_history", tenantId)
        );
    }

    private void assertCancellationWinsAgainstAdministrativeReschedule(
            BookingStatus initialStatus
    ) throws Exception {

        UUID cancellationAdministrator =
                createConcurrencyAdministrator();

        UUID rescheduleAdministrator =
                createConcurrencyAdministrator();

        assertNotEquals(
                cancellationAdministrator,
                rescheduleAdministrator
        );

        Booking before = prepareConcurrentBooking(
                initialStatus,
                cancellationAdministrator
        );

        Instant target =
                before.start().plusSeconds(7200);

        List<Map<String, Object>> statusHistoryBefore =
                administrativeStatusHistory();

        List<BookingRescheduleHistory> rescheduleHistoryBefore =
                administrativeRescheduleHistory();

        assertThat(rescheduleHistoryBefore).isEmpty();

        AtomicReference<Booking> firstResult =
                new AtomicReference<>();

        Instant lowerBound = databaseNow();

        BookingConflictException conflict =
                executeAfterFirstAdministrativeOperation(

                        // TRANSACAO A - CANCELAMENTO

                        () -> {

                            Booking cancelled = cancelBooking.execute(
                                    tenantId,
                                    bookingId,
                                    cancellationAdministrator
                            );

                            assertEquals(
                                    BookingStatus.CANCELLED,
                                    cancelled.status()
                            );

                            assertEquals(
                                    cancelled,
                                    persisted()
                            );

                            assertThat(administrativeStatusHistory())
                                    .hasSize(
                                            statusHistoryBefore.size() + 1
                                    );

                            assertThat(administrativeRescheduleHistory())
                                    .containsExactlyElementsOf(
                                            rescheduleHistoryBefore
                                    );

                            firstResult.set(cancelled);
                        },

                        // TRANSACAO B - REAGENDAMENTO

                        () -> {

                            try {

                                rescheduleBooking.execute(
                                        tenantId,
                                        bookingId,
                                        target,
                                        rescheduleAdministrator,
                                        ADMIN_RESCHEDULE_REASON
                                );

                                throw new AssertionError(
                                        "O reagendamento nao poderia vencer."
                                );

                            } catch (BookingConflictException expected) {

                                return expected;
                            }
                        }
                );

        Instant upperBound = databaseNow();

        assertNotNull(conflict);

        assertNotNull(firstResult.get());

        Booking after = persisted();

        assertEquals(
                firstResult.get(),
                after
        );

        assertAdministrativeCancellationIntegrity(
                before,
                after,
                cancellationAdministrator,
                statusHistoryBefore,
                lowerBound,
                upperBound
        );

        assertEquals(
                before.scheduleRevision(),
                after.scheduleRevision()
        );

        assertThat(administrativeRescheduleHistory())
                .containsExactlyElementsOf(
                        rescheduleHistoryBefore
                );

        // O intervalo original deve estar liberado.

        assertAdministrativeIntervalReleased(
                before.occupiedStart(),
                before.occupiedEnd()
        );

        // O destino rejeitado nao pode ter sido ocupado.

        Instant targetOccupiedStart =
                target.minusSeconds(
                        before.bufferBeforeMinutesSnapshot() * 60L
                );

        Instant targetOccupiedEnd =
                target.plusSeconds(
                        (
                                before.durationMinutesSnapshot()
                                        + before.bufferAfterMinutesSnapshot()
                        ) * 60L
                );

        assertAdministrativeIntervalReleased(
                targetOccupiedStart,
                targetOccupiedEnd
        );
    }

    @Test
    void shouldRejectAdministrativeRescheduleWhenConfirmedCancellationCommitsFirst()
            throws Exception {

        assertCancellationWinsAgainstAdministrativeReschedule(
                BookingStatus.CONFIRMED
        );
    }

    @Test
    void shouldRejectAdministrativeRescheduleWhenPendingCancellationCommitsFirst()
            throws Exception {

        assertCancellationWinsAgainstAdministrativeReschedule(
                BookingStatus.PENDING_CONFIRMATION
        );
    }

    @Test
    void shouldCancelConfirmedBookingAtNewScheduleWhenAdministrativeRescheduleCommitsFirst()
            throws Exception {

        assertAdministrativeCancellationAfterReschedule(
                BookingStatus.CONFIRMED
        );
    }

    @Test
    void shouldCancelPendingBookingAtNewScheduleWhenAdministrativeRescheduleCommitsFirst()
            throws Exception {

        assertAdministrativeCancellationAfterReschedule(
                BookingStatus.PENDING_CONFIRMATION
        );
    }

    private Instant attemptReschedule(Instant target) {

        try {

            return rescheduleBooking.execute(
                    tenantId,
                    bookingId,
                    target,
                    changedBy,
                    "Reagendamento concorrente"
            ).start();

        } catch (BookingConflictException expected) {

            return null;
        }
    }

    private Booking persisted() {
        return bookingRepository.findById(tenantId, bookingId).orElseThrow();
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

    private UUID createConcurrencyAdministrator() {

        UUID userId = UUID.randomUUID();

        concurrencyAdministrators.add(userId);

        TransactionTemplate transaction =
                new TransactionTemplate(transactionManager);

        transaction.executeWithoutResult(status -> {

            int insertedUser = jdbc.update(
                    """
                            INSERT INTO users (
                                id,
                                email,
                                password_hash,
                                full_name,
                                status
                            )
                            VALUES (?, ?, ?, ?, 'ACTIVE')
                            """,
                    userId,
                    "concurrency-admin-" + userId + "@example.test",
                    "test-only",
                    "Administrador de Concorrencia"
            );

            assertEquals(1, insertedUser);

            int insertedMembership = jdbc.update(
                    """
                            INSERT INTO tenant_memberships (
                                tenant_id,
                                user_id,
                                role,
                                status
                            )
                            VALUES (?, ?, 'TENANT_STAFF', 'ACTIVE')
                            """,
                    tenantId,
                    userId
            );

            assertEquals(1, insertedMembership);
        });

        return userId;
    }

    private Booking prepareConcurrentBooking(
            BookingStatus initialStatus,
            UUID administrator
    ) {

        int updated = jdbc.update(
                """
                        UPDATE appointments
                           SET buffer_before_minutes_snapshot = 15,
                               buffer_after_minutes_snapshot = 15,
                               occupied_start_at =
                                   start_at - INTERVAL '15 minutes',
                               occupied_end_at =
                                   end_at + INTERVAL '15 minutes',
                               expires_at =
                                   clock_timestamp() + INTERVAL '10 minutes',
                               updated_at = clock_timestamp()
                         WHERE tenant_id = ?
                           AND id = ?
                           AND status = 'PENDING_CONFIRMATION'
                        """,
                tenantId,
                bookingId
        );

        assertEquals(1, updated);

        if (initialStatus == BookingStatus.CONFIRMED) {

            confirmBooking.execute(
                    tenantId,
                    bookingId,
                    administrator
            );

        } else {

            assertEquals(
                    BookingStatus.PENDING_CONFIRMATION,
                    initialStatus
            );
        }

        Booking prepared = persisted();

        assertEquals(initialStatus, prepared.status());

        assertEquals(
                15,
                prepared.bufferBeforeMinutesSnapshot()
        );

        assertEquals(
                15,
                prepared.bufferAfterMinutesSnapshot()
        );

        assertEquals(
                prepared.start().minusSeconds(900),
                prepared.occupiedStart()
        );

        assertEquals(
                prepared.end().plusSeconds(900),
                prepared.occupiedEnd()
        );

        return prepared;
    }

    private <T> T executeAfterFirstAdministrativeOperation(
            Runnable firstAction,
            Callable<T> concurrentAction
    ) throws Exception {

        CountDownLatch firstActionExecuted =
                new CountDownLatch(1);

        CountDownLatch releaseFirstTransaction =
                new CountDownLatch(1);

        AtomicInteger blockingPid =
                new AtomicInteger();

        TransactionTemplate firstTransaction =
                new TransactionTemplate(transactionManager);

        firstTransaction.setTimeout(45);

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        Future<?> firstOperation = null;

        Future<T> secondOperation = null;

        try {

            // =================================================
            // TRANSACAO A
            // =================================================

            firstOperation = executor.submit(() -> {

                firstTransaction.executeWithoutResult(transaction -> {

                    blockingPid.set(
                            PostgresConcurrencyTestSupport
                                    .currentBackendPid(jdbc)
                    );

                    firstAction.run();

                    firstActionExecuted.countDown();

                    PostgresConcurrencyTestSupport.awaitLatch(
                            releaseFirstTransaction,
                            LOCK_RELEASE_TIMEOUT
                    );
                });
            });

            PostgresConcurrencyTestSupport.awaitLatch(
                    firstActionExecuted,
                    LOCK_OBSERVATION_TIMEOUT
            );

            assertTrue(blockingPid.get() > 0);

            assertFalse(firstOperation.isDone());

            // =================================================
            // TRANSACAO B
            // =================================================

            secondOperation = executor.submit(
                    concurrentAction
            );

            // Confirmar bloqueio real no PostgreSQL.

            PostgresConcurrencyTestSupport.awaitBlockedSessions(
                    jdbc,
                    blockingPid.get(),
                    1,
                    LOCK_OBSERVATION_TIMEOUT
            );

            assertFalse(
                    secondOperation.isDone(),
                    "A segunda operacao deve aguardar a primeira."
            );

            assertTrue(
                    PostgresConcurrencyTestSupport.blockedSessionCount(
                            jdbc,
                            blockingPid.get()
                    ) >= 1
            );

            // =================================================
            // COMMIT DA TRANSACAO A
            // =================================================

            releaseFirstTransaction.countDown();

            firstOperation.get(
                    CONCURRENT_RESULT_TIMEOUT.toSeconds(),
                    TimeUnit.SECONDS
            );

            // =================================================
            // RESULTADO DA TRANSACAO B
            // =================================================

            return secondOperation.get(
                    CONCURRENT_RESULT_TIMEOUT.toSeconds(),
                    TimeUnit.SECONDS
            );

        } finally {

            releaseFirstTransaction.countDown();

            executor.shutdown();

            try {

                if (!executor.awaitTermination(
                        CONCURRENT_RESULT_TIMEOUT.toSeconds(),
                        TimeUnit.SECONDS
                )) {

                    if (firstOperation != null) {

                        firstOperation.cancel(true);
                    }

                    if (secondOperation != null) {

                        secondOperation.cancel(true);
                    }

                    executor.shutdownNow();

                    if (!executor.awaitTermination(
                            10,
                            TimeUnit.SECONDS
                    )) {

                        throw new AssertionError(
                                "As threads de concorrencia nao finalizaram."
                        );
                    }
                }

            } catch (InterruptedException exception) {

                executor.shutdownNow();

                Thread.currentThread().interrupt();

                throw exception;
            }
        }
    }

    private Instant databaseNow() {

        OffsetDateTime now = jdbc.queryForObject(
                "SELECT clock_timestamp()",
                OffsetDateTime.class
        );

        assertNotNull(now);

        return now.toInstant();
    }

    private List<Map<String, Object>> administrativeStatusHistory() {

        return jdbc.queryForList(
                """
                        SELECT *
                          FROM appointment_status_history
                         WHERE tenant_id = ?
                           AND appointment_id = ?
                         ORDER BY changed_at, id
                        """,
                tenantId,
                bookingId
        );
    }

    private List<BookingRescheduleHistory> administrativeRescheduleHistory() {

        return List.copyOf(
                rescheduleHistoryRepository.findByBookingId(
                        tenantId,
                        bookingId
                )
        );
    }

    private void assertAdministrativeSnapshotsPreserved(
            Booking before,
            Booking after
    ) {

        assertThat(after)
                .usingRecursiveComparison()
                .ignoringFields(
                        "status",
                        "start",
                        "end",
                        "occupiedStart",
                        "occupiedEnd",
                        "updatedAt",
                        "scheduleRevision"
                )
                .isEqualTo(before);
    }

    private void assertAdministrativeIntervalReleased(
            Instant occupiedStart,
            Instant occupiedEnd
    ) {

        Integer activeOccupancies = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                          FROM appointments
                         WHERE tenant_id = ?
                           AND professional_id = ?
                           AND occupied_start_at < ?
                           AND occupied_end_at > ?
                           AND status IN (
                               'PENDING_CONFIRMATION',
                               'CONFIRMED',
                               'COMPLETED'
                           )
                        """,
                Integer.class,
                tenantId,
                professionalId,
                Timestamp.from(occupiedEnd),
                Timestamp.from(occupiedStart)
        );

        assertEquals(
                0,
                activeOccupancies,
                "O intervalo fisico deve estar liberado."
        );
    }

    private void assertAdministrativeCancellationIntegrity(
            Booking previous,
            Booking cancelled,
            UUID administrator,
            List<Map<String, Object>> historyBefore,
            Instant lowerBound,
            Instant upperBound
    ) {

        assertEquals(
                BookingStatus.CANCELLED,
                cancelled.status()
        );

        assertThat(cancelled)
                .usingRecursiveComparison()
                .ignoringFields(
                        "status",
                        "updatedAt"
                )
                .isEqualTo(previous);

        assertThat(cancelled.updatedAt())
                .isBetween(lowerBound, upperBound)
                .isBefore(cancelled.start());

        assertEquals(
                0,
                cancelled.updatedAt().getNano() % 1000
        );

        if (previous.status() ==
                BookingStatus.PENDING_CONFIRMATION) {

            assertThat(cancelled.updatedAt())
                    .isBefore(previous.expiresAt());
        }

        List<Map<String, Object>> historyAfter =
                administrativeStatusHistory();

        assertThat(historyAfter)
                .hasSize(historyBefore.size() + 1)
                .containsAll(historyBefore);

        Integer matchingCancellation = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                          FROM appointment_status_history h
                          JOIN appointments a
                            ON a.tenant_id = h.tenant_id
                           AND a.id = h.appointment_id
                         WHERE h.tenant_id = ?
                           AND h.appointment_id = ?
                           AND h.previous_status = ?
                           AND h.new_status = 'CANCELLED'
                           AND h.actor_type = 'ADMIN_USER'
                           AND h.changed_by = ?
                           AND h.actor_customer_id IS NULL
                           AND h.reason IS NULL
                           AND h.changed_at = a.updated_at
                           AND a.status = 'CANCELLED'
                        """,
                Integer.class,
                tenantId,
                bookingId,
                previous.status().name(),
                administrator
        );

        assertEquals(1, matchingCancellation);

        Integer cancellationCount = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                          FROM appointment_status_history
                         WHERE tenant_id = ?
                           AND appointment_id = ?
                           AND new_status = 'CANCELLED'
                        """,
                Integer.class,
                tenantId,
                bookingId
        );

        assertEquals(1, cancellationCount);

        assertEquals(
                0,
                count(
                        "booking_policy_override_audit",
                        tenantId
                )
        );

        assertEquals(
                1,
                count("appointments", tenantId)
        );
    }

    private void assertAdministrativeRescheduleIntegrity(
            Booking before,
            Booking rescheduled,
            Instant target,
            UUID administrator,
            List<BookingRescheduleHistory> historyBefore
    ) {

        assertAdministrativeSnapshotsPreserved(
                before,
                rescheduled
        );

        assertEquals(
                before.status(),
                rescheduled.status()
        );

        assertEquals(
                target,
                rescheduled.start()
        );

        assertEquals(
                target.plusSeconds(
                        before.durationMinutesSnapshot() * 60L
                ),
                rescheduled.end()
        );

        assertEquals(
                target.minusSeconds(
                        before.bufferBeforeMinutesSnapshot() * 60L
                ),
                rescheduled.occupiedStart()
        );

        assertEquals(
                rescheduled.end().plusSeconds(
                        before.bufferAfterMinutesSnapshot() * 60L
                ),
                rescheduled.occupiedEnd()
        );

        assertEquals(
                before.scheduleRevision() + 1,
                rescheduled.scheduleRevision()
        );

        List<BookingRescheduleHistory> historyAfter =
                administrativeRescheduleHistory();

        assertThat(historyAfter)
                .hasSize(historyBefore.size() + 1)
                .containsAll(historyBefore);

        List<BookingRescheduleHistory> newEntries =
                historyAfter.stream()
                        .filter(entry -> !historyBefore.contains(entry))
                        .toList();

        assertThat(newEntries).hasSize(1);

        BookingRescheduleHistory history =
                newEntries.getFirst();

        assertEquals(tenantId, history.tenantId());

        assertEquals(bookingId, history.bookingId());

        assertEquals(
                before.start(),
                history.previousStartAt()
        );

        assertEquals(
                before.end(),
                history.previousEndAt()
        );

        assertEquals(
                rescheduled.start(),
                history.newStartAt()
        );

        assertEquals(
                rescheduled.end(),
                history.newEndAt()
        );

        assertEquals(
                BookingActorType.ADMIN_USER,
                history.actorType()
        );

        assertEquals(
                administrator,
                history.changedBy()
        );

        assertNull(history.actorCustomerId());

        assertEquals(
                ADMIN_RESCHEDULE_REASON,
                history.reason()
        );

        assertEquals(
                0,
                count(
                        "booking_policy_override_audit",
                        tenantId
                )
        );
    }

    private void assertAdministrativeCancellationAfterReschedule(
            BookingStatus initialStatus
    ) throws Exception {

        UUID rescheduleAdministrator =
                createConcurrencyAdministrator();

        UUID cancellationAdministrator =
                createConcurrencyAdministrator();

        assertNotEquals(
                rescheduleAdministrator,
                cancellationAdministrator
        );

        Booking before = prepareConcurrentBooking(
                initialStatus,
                rescheduleAdministrator
        );

        Instant target =
                before.start().plusSeconds(7200);

        List<Map<String, Object>> statusHistoryBefore =
                administrativeStatusHistory();

        List<BookingRescheduleHistory> rescheduleHistoryBefore =
                administrativeRescheduleHistory();

        assertThat(rescheduleHistoryBefore).isEmpty();

        AtomicReference<Booking> rescheduledReference =
                new AtomicReference<>();

        AtomicReference<List<BookingRescheduleHistory>>
                committedRescheduleHistory =
                new AtomicReference<>();

        Instant lowerBound = databaseNow();

        Booking cancellationResult =
                executeAfterFirstAdministrativeOperation(

                        // TRANSACAO A - REAGENDAMENTO

                        () -> {

                            Booking result =
                                    rescheduleBooking.execute(
                                            tenantId,
                                            bookingId,
                                            target,
                                            rescheduleAdministrator,
                                            ADMIN_RESCHEDULE_REASON
                                    );

                            assertEquals(
                                    target,
                                    result.start()
                            );

                            // Recarregar para utilizar a precisao
                            // efetivamente persistida pelo PostgreSQL.

                            Booking rescheduled = persisted();

                            assertAdministrativeRescheduleIntegrity(
                                    before,
                                    rescheduled,
                                    target,
                                    rescheduleAdministrator,
                                    rescheduleHistoryBefore
                            );

                            assertThat(administrativeStatusHistory())
                                    .containsExactlyElementsOf(
                                            statusHistoryBefore
                                    );

                            rescheduledReference.set(
                                    rescheduled
                            );

                            committedRescheduleHistory.set(
                                    administrativeRescheduleHistory()
                            );
                        },

                        // TRANSACAO B - CANCELAMENTO

                        () -> cancelBooking.execute(
                                tenantId,
                                bookingId,
                                cancellationAdministrator
                        )
                );

        Instant upperBound = databaseNow();

        assertNotNull(rescheduledReference.get());

        assertNotNull(committedRescheduleHistory.get());

        Booking rescheduled =
                rescheduledReference.get();

        Booking after = persisted();

        assertEquals(
                cancellationResult,
                after
        );

        assertAdministrativeCancellationIntegrity(
                rescheduled,
                after,
                cancellationAdministrator,
                statusHistoryBefore,
                lowerBound,
                upperBound
        );

        assertAdministrativeSnapshotsPreserved(
                before,
                after
        );

        assertEquals(
                target,
                after.start()
        );

        assertEquals(
                rescheduled.end(),
                after.end()
        );

        assertEquals(
                rescheduled.occupiedStart(),
                after.occupiedStart()
        );

        assertEquals(
                rescheduled.occupiedEnd(),
                after.occupiedEnd()
        );

        assertEquals(
                before.scheduleRevision() + 1,
                after.scheduleRevision()
        );

        // O cancelamento nao pode modificar o historico
        // de reagendamento produzido pela primeira transacao.

        assertThat(administrativeRescheduleHistory())
                .containsExactlyElementsOf(
                        committedRescheduleHistory.get()
                );

        assertAdministrativeIntervalReleased(
                before.occupiedStart(),
                before.occupiedEnd()
        );

        assertAdministrativeIntervalReleased(
                rescheduled.occupiedStart(),
                rescheduled.occupiedEnd()
        );
    }
}
