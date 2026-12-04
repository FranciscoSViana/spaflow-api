package com.spaflow.booking.application.usecase;

import com.spaflow.availability.application.port.out.TenantTimezonePort;
import com.spaflow.availability.application.usecase.FindAvailableSlotsUseCase;
import com.spaflow.availability.domain.model.AvailableSlot;
import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.application.port.out.BookingRescheduleHistoryRepositoryPort;
import com.spaflow.booking.domain.exception.BookingConflictException;
import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.domain.model.BookingRescheduleHistory;
import com.spaflow.booking.support.PostgresConcurrencyTestSupport;
import com.spaflow.shared.application.port.out.ScheduleLockPort;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@Testcontainers
@SpringBootTest
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.AFTER_CLASS
)
class RescheduleBookingIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17");

    @DynamicPropertySource
    static void configureDatabase(DynamicPropertyRegistry registry) {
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
    private PlatformTransactionManager transactionManager;

    @Autowired
    private RescheduleBookingUseCase useCase;

    @Autowired
    private BookingRepositoryPort bookingRepository;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private BookingRescheduleHistoryRepositoryPort historyRepository;

    @Autowired
    private ScheduleLockPort scheduleLock;

    @MockitoBean
    private FindAvailableSlotsUseCase findAvailableSlots;

    @MockitoBean
    private TenantTimezonePort timezonePort;

    private UUID tenantId;
    private UUID customerId;
    private UUID categoryId;
    private UUID serviceId;
    private UUID professionalId;
    private UUID bookingId;
    private UUID changedBy;

    private Instant originalStart;
    private Instant originalEnd;
    private Instant requestedStart;

    @BeforeEach
    void setUp() {
        tenantId = UUID.randomUUID();
        customerId = UUID.randomUUID();
        categoryId = UUID.randomUUID();
        serviceId = UUID.randomUUID();
        professionalId = UUID.randomUUID();
        bookingId = UUID.randomUUID();
        changedBy = UUID.randomUUID();

        // Horários futuros, alinhados a intervalos de 15 minutos.
        Instant base = Instant.now()
                .plus(7, ChronoUnit.DAYS)
                .truncatedTo(ChronoUnit.HOURS);

        originalStart = base;
        originalEnd = base.plus(75, ChronoUnit.MINUTES);
        requestedStart = base.plus(5, ChronoUnit.HOURS);

        insertFixtures();
    }

    @AfterEach
    void cleanUp() {

        if (tenantId == null) {
            return;
        }

        jdbc.update(
                """
                        DELETE FROM appointment_reschedule_history
                        WHERE tenant_id = ?
                        """,
                tenantId
        );

        jdbc.update(
                """
                        DELETE FROM appointments
                        WHERE tenant_id = ?
                        """,
                tenantId
        );

        jdbc.update(
                """
                        DELETE FROM professional_services
                        WHERE tenant_id = ?
                        """,
                tenantId
        );

        jdbc.update(
                """
                        DELETE FROM professionals
                        WHERE tenant_id = ?
                        """,
                tenantId
        );

        jdbc.update(
                """
                        DELETE FROM spa_services
                        WHERE tenant_id = ?
                        """,
                tenantId
        );

        jdbc.update(
                """
                        DELETE FROM service_categories
                        WHERE tenant_id = ?
                        """,
                tenantId
        );

        jdbc.update(
                """
                        DELETE FROM customers
                        WHERE tenant_id = ?
                        """,
                tenantId
        );

        jdbc.update(
                """
                        DELETE FROM tenants
                        WHERE id = ?
                        """,
                tenantId
        );
    }

    @Test
    void shouldPersistRescheduleAndHistoryAtomically() {

        configureAvailableSlot();

        Instant expectedEnd = requestedStart.plus(
                75,
                ChronoUnit.MINUTES
        );

        Booking result = useCase.execute(
                tenantId,
                bookingId,
                requestedStart,
                changedBy,
                "Cliente solicitou novo horário"
        );

        assertNotNull(result);
        assertEquals(requestedStart, result.start());
        assertEquals(expectedEnd, result.end());

        // Consultar novamente o PostgreSQL.
        Booking persisted = bookingRepository
                .findById(tenantId, bookingId)
                .orElseThrow();

        assertAll(
                () -> assertEquals(
                        requestedStart,
                        persisted.start()
                ),
                () -> assertEquals(
                        expectedEnd,
                        persisted.end()
                )
        );

        // Consultar o histórico pelo repositório JDBC real.
        List<BookingRescheduleHistory> histories =
                historyRepository.findByBookingId(
                        tenantId,
                        bookingId
                );

        assertEquals(1, histories.size());

        BookingRescheduleHistory history = histories.get(0);

        assertAll(
                () -> assertEquals(tenantId, history.tenantId()),
                () -> assertEquals(bookingId, history.bookingId()),
                () -> assertEquals(
                        originalStart,
                        history.previousStartAt()
                ),
                () -> assertEquals(
                        originalEnd,
                        history.previousEndAt()
                ),
                () -> assertEquals(
                        requestedStart,
                        history.newStartAt()
                ),
                () -> assertEquals(
                        expectedEnd,
                        history.newEndAt()
                ),
                () -> assertEquals(
                        changedBy,
                        history.changedBy()
                ),
                () -> assertEquals(
                        "Cliente solicitou novo horário",
                        history.reason()
                ),
                () -> assertNotNull(history.changedAt())
        );
    }

    @Test
    void shouldRollbackWhenRealHistoryInsertFails() {

        configureAvailableSlot();

        // Constraint temporária, criada somente no banco
        // isolado deste teste de integração.
        jdbc.execute("""
                ALTER TABLE appointment_reschedule_history
                ADD CONSTRAINT ck_test_force_history_failure
                CHECK (reason <> 'FORCE_HISTORY_FAILURE')
                """);

        try {
            Booking before = bookingRepository
                    .findById(tenantId, bookingId)
                    .orElseThrow();

            assertThrows(
                    DataIntegrityViolationException.class,
                    () -> useCase.execute(
                            tenantId,
                            bookingId,
                            requestedStart,
                            changedBy,
                            "FORCE_HISTORY_FAILURE"
                    )
            );

            // A transação já terminou com exceção.
            // Verificar o estado realmente persistido.
            Booking after = bookingRepository
                    .findById(tenantId, bookingId)
                    .orElseThrow();

            assertAll(
                    () -> assertEquals(
                            before.start(),
                            after.start()
                    ),
                    () -> assertEquals(
                            before.end(),
                            after.end()
                    ),
                    () -> assertEquals(
                            before.occupiedStart(),
                            after.occupiedStart()
                    ),
                    () -> assertEquals(
                            before.occupiedEnd(),
                            after.occupiedEnd()
                    ),
                    () -> assertEquals(
                            before.updatedAt(),
                            after.updatedAt()
                    )
            );

            List<BookingRescheduleHistory> histories =
                    historyRepository.findByBookingId(
                            tenantId,
                            bookingId
                    );

            assertTrue(histories.isEmpty());

        } finally {
            jdbc.execute("""
                    ALTER TABLE appointment_reschedule_history
                    DROP CONSTRAINT IF EXISTS
                    ck_test_force_history_failure
                    """);
        }
    }

    @Test
    void shouldRejectOverlappingSchedule() {

        UUID secondBookingId = UUID.randomUUID();

        Instant occupiedEnd = requestedStart.plus(
                75,
                ChronoUnit.MINUTES
        );

        jdbc.update(
                """
                        INSERT INTO appointments (
                            id,
                            tenant_id,
                            customer_id,
                            professional_id,
                            service_id,
                            start_at,
                            end_at,
                            occupied_start_at,
                            occupied_end_at,
                            status,
                            service_name_snapshot,
                            duration_minutes_snapshot,
                            buffer_before_minutes_snapshot,
                            buffer_after_minutes_snapshot,
                            price_snapshot,
                            created_at,
                            updated_at
                        )
                        VALUES (
                            ?, ?, ?, ?, ?,
                            ?, ?, ?, ?, ?,
                            ?, ?, ?, ?, ?,
                            ?, ?
                        )
                        """,
                secondBookingId,
                tenantId,
                customerId,
                professionalId,
                serviceId,
                Timestamp.from(requestedStart),
                Timestamp.from(occupiedEnd),
                Timestamp.from(requestedStart),
                Timestamp.from(occupiedEnd),
                "CONFIRMED",
                "Massagem Relaxante",
                75,
                0,
                0,
                new BigDecimal("150.00"),
                Timestamp.from(Instant.now()),
                Timestamp.from(Instant.now())
        );

        Booking original = bookingRepository
                .findById(tenantId, bookingId)
                .orElseThrow();

        assertThrows(
                BookingConflictException.class,
                () -> updateSchedule(
                        original,
                        requestedStart,
                        original.updatedAt().plus(
                                1,
                                ChronoUnit.SECONDS
                        )
                )
        );

        Booking persisted = bookingRepository
                .findById(tenantId, bookingId)
                .orElseThrow();

        assertEquals(original.start(), persisted.start());
    }

    @Test
    void shouldRejectScheduleUpdateFromAnotherTenant() {

        Booking original = bookingRepository
                .findById(tenantId, bookingId)
                .orElseThrow();

        UUID anotherTenantId = UUID.randomUUID();

        boolean updated = bookingRepository
                .updateScheduleIfCurrent(
                        anotherTenantId,
                        bookingId,
                        original.status(),
                        original.start(),
                        original.updatedAt(),
                        original.scheduleRevision(),
                        requestedStart,
                        requestedStart.plus(
                                75,
                                ChronoUnit.MINUTES
                        ),
                        requestedStart,
                        requestedStart.plus(
                                75,
                                ChronoUnit.MINUTES
                        ),
                        original.updatedAt()
                                .plus(1, ChronoUnit.SECONDS)
                );

        assertFalse(updated);

        assertTrue(
                bookingRepository.findById(
                        anotherTenantId,
                        bookingId
                ).isEmpty()
        );

        Booking persisted = bookingRepository
                .findById(tenantId, bookingId)
                .orElseThrow();

        assertEquals(original.start(), persisted.start());
        assertEquals(original.updatedAt(), persisted.updatedAt());
    }

    @Test
    void shouldAllowOnlyOneConcurrentScheduleUpdate() throws Exception {

        Instant startA = requestedStart;

        Instant startB = requestedStart.plus(
                2,
                ChronoUnit.HOURS
        );

        CountDownLatch bothRead = new CountDownLatch(2);
        CountDownLatch releaseUpdates = new CountDownLatch(1);

        try (ExecutorService executor =
                     Executors.newFixedThreadPool(2)) {

            Future<Boolean> futureA = executor.submit(
                    () -> concurrentUpdate(
                            startA,
                            bothRead,
                            releaseUpdates
                    )
            );

            Future<Boolean> futureB = executor.submit(
                    () -> concurrentUpdate(
                            startB,
                            bothRead,
                            releaseUpdates
                    )
            );

            assertTrue(
                    bothRead.await(10, TimeUnit.SECONDS),
                    "As duas transações não concluíram a leitura."
            );

            // Libera as duas atualizações após ambas
            // terem lido o mesmo estado inicial.
            releaseUpdates.countDown();

            boolean resultA = futureA.get(
                    15,
                    TimeUnit.SECONDS
            );

            boolean resultB = futureB.get(
                    15,
                    TimeUnit.SECONDS
            );

            // XOR: exatamente uma atualização aceita.
            assertTrue(
                    resultA ^ resultB,
                    "Exatamente uma atualização deve ser aceita."
            );

            Booking persisted = bookingRepository
                    .findById(tenantId, bookingId)
                    .orElseThrow();

            Instant expectedStart = resultA
                    ? startA
                    : startB;

            assertEquals(expectedStart, persisted.start());

        } finally {
            // Libera threads mesmo se a sincronização falhar.
            releaseUpdates.countDown();
        }
    }

    @Test
    void shouldRejectScheduleUpdateWithStaleData() {

        Booking original = bookingRepository
                .findById(tenantId, bookingId)
                .orElseThrow();

        Instant firstStart = requestedStart;

        Instant secondStart = requestedStart.plus(
                2,
                ChronoUnit.HOURS
        );

        Instant firstUpdatedAt = original.updatedAt()
                .plus(1, ChronoUnit.SECONDS);

        assertTrue(
                updateSchedule(
                        original,
                        firstStart,
                        firstUpdatedAt
                )
        );

        // A segunda operação utiliza o snapshot antigo.
        boolean secondUpdated = updateSchedule(
                original,
                secondStart,
                firstUpdatedAt.plus(1, ChronoUnit.SECONDS)
        );

        assertFalse(secondUpdated);

        Booking persisted = bookingRepository
                .findById(tenantId, bookingId)
                .orElseThrow();

        assertEquals(firstStart, persisted.start());
        assertEquals(firstUpdatedAt, persisted.updatedAt());
    }

    @Test
    void shouldUpdateScheduleWhenExpectedValuesMatch() {

        Booking current = bookingRepository
                .findById(tenantId, bookingId)
                .orElseThrow();

        Instant newStart = requestedStart;
        Instant updatedAt = current.updatedAt()
                .plus(1, ChronoUnit.SECONDS);

        boolean updated = updateSchedule(
                current,
                newStart,
                updatedAt
        );

        assertTrue(updated);

        Booking persisted = bookingRepository
                .findById(tenantId, bookingId)
                .orElseThrow();

        assertAll(
                () -> assertEquals(newStart, persisted.start()),
                () -> assertEquals(
                        newStart.plus(75, ChronoUnit.MINUTES),
                        persisted.end()
                ),
                () -> assertEquals(updatedAt, persisted.updatedAt())
        );
    }

    @Test
    void shouldPersistOnlyOneHistoryWhenTwoReschedulesCompete() throws Exception {

        Instant requestedStartA = requestedStart;

        Instant requestedStartB = requestedStart.plus(
                2,
                ChronoUnit.HOURS
        );

        ZoneId zone = ZoneId.of("America/Sao_Paulo");

        when(timezonePort.timezone(tenantId))
                .thenReturn(zone);

        AvailableSlot slotA = mock(AvailableSlot.class);
        AvailableSlot slotB = mock(AvailableSlot.class);

        when(slotA.start()).thenReturn(
                requestedStartA.atZone(zone).toOffsetDateTime()
        );

        when(slotB.start()).thenReturn(
                requestedStartB.atZone(zone).toOffsetDateTime()
        );

        // CORREÇÃO 1:
        // Configurar o método utilizado pelo fluxo transacional.
        when(findAvailableSlots.executeForWrite(
                eq(tenantId),
                eq(professionalId),
                any(LocalDate.class),
                eq(75),
                eq(0),
                eq(0),
                eq(15),
                eq(bookingId)
        )).thenReturn(List.of(slotA, slotB));

        Booking original = bookingRepository
                .findById(tenantId, bookingId)
                .orElseThrow();

        CountDownLatch lockAcquired =
                new CountDownLatch(1);

        CountDownLatch releaseLock =
                new CountDownLatch(1);

        CompletableFuture<Integer> blockerPid =
                new CompletableFuture<>();

        try (ExecutorService executor =
                     Executors.newFixedThreadPool(3)) {

            Future<?> blocker = executor.submit(() -> {

                TransactionTemplate transaction =
                        new TransactionTemplate(transactionManager);

                transaction.setTimeout(60);

                transaction.executeWithoutResult(status -> {

                    jdbc.execute(
                            "SET LOCAL lock_timeout = '20s'"
                    );

                    jdbc.execute(
                            "SET LOCAL statement_timeout = '30s'"
                    );

                    scheduleLock.acquire(tenantId);

                    blockerPid.complete(
                            PostgresConcurrencyTestSupport
                                    .currentBackendPid(jdbc)
                    );

                    lockAcquired.countDown();

                    PostgresConcurrencyTestSupport.awaitLatch(
                            releaseLock,
                            Duration.ofSeconds(45)
                    );
                });
            });

            Future<RescheduleAttempt> futureA;
            Future<RescheduleAttempt> futureB;

            try {

                assertTrue(
                        lockAcquired.await(
                                15,
                                TimeUnit.SECONDS
                        ),
                        "O coordenador não adquiriu o lock."
                );

                int pid = blockerPid.get(
                        5,
                        TimeUnit.SECONDS
                );

                futureA = executor.submit(
                        () -> attemptReschedule(
                                requestedStartA,
                                "Reagendamento A"
                        )
                );

                futureB = executor.submit(
                        () -> attemptReschedule(
                                requestedStartB,
                                "Reagendamento B"
                        )
                );

                // As duas operações devem estar aguardando
                // o lock mantido pelo coordenador.
                PostgresConcurrencyTestSupport.awaitBlockedSessions(
                        jdbc,
                        pid,
                        2,
                        Duration.ofSeconds(15)
                );

                assertEquals(
                        2,
                        PostgresConcurrencyTestSupport
                                .blockedSessionCount(jdbc, pid),
                        "As duas operações devem aguardar o lock."
                );

                // Nenhum reagendamento pode ter sido
                // persistido enquanto o lock estiver retido.
                Booking beforeRelease = bookingRepository
                        .findById(tenantId, bookingId)
                        .orElseThrow();

                assertEquals(
                        original.scheduleRevision(),
                        beforeRelease.scheduleRevision()
                );

                assertEquals(
                        original.start(),
                        beforeRelease.start()
                );

                assertTrue(
                        historyRepository.findByBookingId(
                                tenantId,
                                bookingId
                        ).isEmpty()
                );

            } finally {
                releaseLock.countDown();
            }

            // Garantir que a transação coordenadora terminou.
            blocker.get(20, TimeUnit.SECONDS);

            RescheduleAttempt resultA = futureA.get(
                    30,
                    TimeUnit.SECONDS
            );

            RescheduleAttempt resultB = futureB.get(
                    30,
                    TimeUnit.SECONDS
            );

            // CORREÇÃO 2:
            // Preservar a asserção XOR e melhorar o diagnóstico.
            assertTrue(
                    resultA.success() ^ resultB.success(),
                    () -> """
                            Exatamente um reagendamento deve vencer.
                            
                            Operação A:
                              Sucesso: %s
                              Erro: %s
                            
                            Operação B:
                              Sucesso: %s
                              Erro: %s
                            """.formatted(
                            resultA.success(),
                            resultA.error(),
                            resultB.success(),
                            resultB.error()
                    )
            );

            RescheduleAttempt loser = resultA.success()
                    ? resultB
                    : resultA;

            assertInstanceOf(
                    BookingConflictException.class,
                    loser.error()
            );

            Instant winningStart = resultA.success()
                    ? requestedStartA
                    : requestedStartB;

            Booking persisted = bookingRepository
                    .findById(tenantId, bookingId)
                    .orElseThrow();

            assertAll(
                    () -> assertEquals(
                            winningStart,
                            persisted.start()
                    ),
                    () -> assertEquals(
                            winningStart.plus(
                                    75,
                                    ChronoUnit.MINUTES
                            ),
                            persisted.end()
                    ),
                    () -> assertEquals(
                            original.scheduleRevision() + 1,
                            persisted.scheduleRevision()
                    ),
                    () -> assertEquals(
                            original.status(),
                            persisted.status()
                    )
            );

            List<BookingRescheduleHistory> histories =
                    historyRepository.findByBookingId(
                            tenantId,
                            bookingId
                    );

            assertEquals(
                    1,
                    histories.size(),
                    "Somente a operação vencedora deve gerar histórico."
            );

            BookingRescheduleHistory history =
                    histories.getFirst();

            assertAll(
                    () -> assertEquals(
                            original.start(),
                            history.previousStartAt()
                    ),
                    () -> assertEquals(
                            original.end(),
                            history.previousEndAt()
                    ),
                    () -> assertEquals(
                            winningStart,
                            history.newStartAt()
                    ),
                    () -> assertEquals(
                            winningStart.plus(
                                    75,
                                    ChronoUnit.MINUTES
                            ),
                            history.newEndAt()
                    ),
                    () -> assertEquals(
                            changedBy,
                            history.changedBy()
                    ),
                    () -> assertEquals(
                            resultA.success()
                                    ? "Reagendamento A"
                                    : "Reagendamento B",
                            history.reason()
                    )
            );

            // CORREÇÃO 3:
            // Somente a operação vencedora deve consultar
            // a disponibilidade física.
            verify(findAvailableSlots, times(1)).executeForWrite(
                    eq(tenantId),
                    eq(professionalId),
                    any(LocalDate.class),
                    eq(75),
                    eq(0),
                    eq(0),
                    eq(15),
                    eq(bookingId)
            );

            // Garantir que o fluxo de escrita não utiliza
            // a consulta lógica de disponibilidade.
            verify(findAvailableSlots, never()).execute(
                    eq(tenantId),
                    eq(professionalId),
                    any(LocalDate.class),
                    eq(75),
                    eq(0),
                    eq(0),
                    eq(15),
                    eq(bookingId)
            );
        }
    }

    @Test
    void shouldPersistExpirationForPendingBooking() {

        Timestamp expiresAt = jdbc.queryForObject(
                """
                        SELECT expires_at
                        FROM appointments
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                Timestamp.class,
                tenantId,
                bookingId
        );

        assertNotNull(expiresAt);

        assertTrue(
                expiresAt.toInstant().isAfter(Instant.now())
        );
    }

    private RescheduleAttempt attemptReschedule(
            Instant newStart,
            String reason
    ) {
        try {
            useCase.execute(
                    tenantId,
                    bookingId,
                    newStart,
                    changedBy,
                    reason
            );

            return new RescheduleAttempt(true, null);

        } catch (BookingConflictException exception) {
            return new RescheduleAttempt(false, exception);
        }
    }

    private boolean concurrentUpdate(
            Instant newStart,
            CountDownLatch bothRead,
            CountDownLatch releaseUpdates
    ) {

        TransactionTemplate transaction =
                new TransactionTemplate(transactionManager);

        transaction.setTimeout(15);

        Boolean result = transaction.execute(status -> {

            Booking snapshot = bookingRepository
                    .findById(tenantId, bookingId)
                    .orElseThrow();

            bothRead.countDown();

            try {
                if (!releaseUpdates.await(
                        10,
                        TimeUnit.SECONDS
                )) {
                    throw new IllegalStateException(
                            "Timeout aguardando liberação."
                    );
                }
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();

                throw new IllegalStateException(
                        "Transação interrompida.",
                        exception
                );
            }

            Instant updatedAt = snapshot.updatedAt()
                    .plus(1, ChronoUnit.SECONDS);

            return updateSchedule(
                    snapshot,
                    newStart,
                    updatedAt
            );
        });

        return Boolean.TRUE.equals(result);
    }

    private boolean updateSchedule(
            Booking current,
            Instant newStart,
            Instant updatedAt
    ) {
        Instant newEnd = newStart.plus(
                current.durationMinutesSnapshot(),
                ChronoUnit.MINUTES
        );

        Instant occupiedStart = newStart.minus(
                current.bufferBeforeMinutesSnapshot(),
                ChronoUnit.MINUTES
        );

        Instant occupiedEnd = newEnd.plus(
                current.bufferAfterMinutesSnapshot(),
                ChronoUnit.MINUTES
        );

        return bookingRepository.updateScheduleIfCurrent(
                current.tenantId(),
                current.id(),
                current.status(),
                current.start(),
                current.updatedAt(),
                current.scheduleRevision(),
                newStart,
                newEnd,
                occupiedStart,
                occupiedEnd,
                updatedAt
        );
    }

    private void configureAvailableSlot() {

        ZoneId zone = ZoneId.of("America/Sao_Paulo");

        when(timezonePort.timezone(tenantId))
                .thenReturn(zone);

        AvailableSlot slot = mock(AvailableSlot.class);

        when(slot.start()).thenReturn(
                requestedStart
                        .atZone(zone)
                        .toOffsetDateTime()
        );

        when(findAvailableSlots.executeForWrite(
                eq(tenantId),
                eq(professionalId),
                any(LocalDate.class),
                eq(75),
                eq(0),
                eq(0),
                eq(15),
                eq(bookingId)
        )).thenReturn(List.of(slot));
    }

    private void insertFixtures() {

        Instant now = Instant.now();

        jdbc.update(
                """
                        INSERT INTO tenants (id, name, slug)
                        VALUES (?, ?, ?)
                        """,
                tenantId,
                "SpaFlow Integration Test",
                "test-" + tenantId
        );

        jdbc.update(
                """
                        INSERT INTO customers (
                            id, tenant_id, full_name, phone
                        )
                        VALUES (?, ?, ?, ?)
                        """,
                customerId,
                tenantId,
                "Cliente Teste",
                "119" + customerId.toString()
                        .replace("-", "")
                        .substring(0, 8)
        );

        jdbc.update(
                """
                        INSERT INTO service_categories (
                            id, tenant_id, name,
                            active, created_at, updated_at
                        )
                        VALUES (?, ?, ?, TRUE, ?, ?)
                        """,
                categoryId,
                tenantId,
                "Massagens",
                Timestamp.from(now),
                Timestamp.from(now)
        );

        jdbc.update(
                """
                        INSERT INTO spa_services (
                            id, tenant_id, category_id,
                            name, duration_minutes, price,
                            status, created_at, updated_at
                        )
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                serviceId,
                tenantId,
                categoryId,
                "Massagem Relaxante",
                75,
                new BigDecimal("150.00"),
                "ACTIVE",
                Timestamp.from(now),
                Timestamp.from(now)
        );

        jdbc.update(
                """
                        INSERT INTO professionals (
                            id, tenant_id, full_name,
                            status, created_at, updated_at
                        )
                        VALUES (?, ?, ?, ?, ?, ?)
                        """,
                professionalId,
                tenantId,
                "Profissional Teste",
                "ACTIVE",
                Timestamp.from(now),
                Timestamp.from(now)
        );

        jdbc.update(
                """
                        INSERT INTO professional_services (
                            tenant_id,
                            professional_id,
                            service_id,
                            created_at
                        )
                        VALUES (?, ?, ?, ?)
                        """,
                tenantId,
                professionalId,
                serviceId,
                Timestamp.from(now)
        );

        jdbc.update(
                """
                        INSERT INTO appointments (
                            id,
                            tenant_id,
                            customer_id,
                            professional_id,
                            service_id,
                            start_at,
                            end_at,
                            occupied_start_at,
                            occupied_end_at,
                            status,
                            service_name_snapshot,
                            duration_minutes_snapshot,
                            buffer_before_minutes_snapshot,
                            buffer_after_minutes_snapshot,
                            price_snapshot,
                            expires_at,
                            created_at,
                            updated_at
                        )
                        VALUES (
                            ?, ?, ?, ?, ?,
                            ?, ?, ?, ?, ?,
                            ?, ?, ?, ?, ?,
                            ?, ?, ?
                        )
                        """,
                bookingId,
                tenantId,
                customerId,
                professionalId,
                serviceId,
                Timestamp.from(originalStart),
                Timestamp.from(originalEnd),
                Timestamp.from(originalStart),
                Timestamp.from(originalEnd),
                "PENDING_CONFIRMATION",
                "Massagem Relaxante",
                75,
                0,
                0,
                new BigDecimal("150.00"),
                Timestamp.from(now.plus(30, ChronoUnit.MINUTES)),
                Timestamp.from(now),
                Timestamp.from(now)
        );

        assertTrue(
                bookingRepository.isOperationallyEligible(
                        tenantId,
                        professionalId,
                        serviceId
                ),
                "A fixture deve possuir elegibilidade operacional."
        );
    }

    private record RescheduleAttempt(
            boolean success,
            Throwable error
    ) {
    }
}
