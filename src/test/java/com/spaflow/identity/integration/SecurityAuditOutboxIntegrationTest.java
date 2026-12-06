package com.spaflow.identity.integration;

import com.spaflow.identity.application.port.out.SecurityAuditOutboxRepositoryPort;
import com.spaflow.identity.application.usecase.SecurityAuditOutboxApplicationService;
import com.spaflow.identity.application.usecase.SecurityAuditOutboxWorker;
import com.spaflow.identity.domain.model.SecurityAuditEvent;
import com.spaflow.identity.domain.model.SecurityAuditEventType;
import com.spaflow.identity.domain.model.SecurityAuditOutboxPolicy;
import com.spaflow.identity.domain.model.SecurityAuditOutcome;
import com.spaflow.shared.support.TestJwtKeys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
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

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.UUID;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "spaflow.security.audit.outbox.scheduler-enabled=false",
        "spaflow.public-booking.verification.outbox.enabled=false"
})
@Testcontainers
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.AFTER_CLASS
)
class SecurityAuditOutboxIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:17")
                    .withDatabaseName("spaflow_test")
                    .withUsername("spaflow_test")
                    .withPassword("spaflow_test");

    @DynamicPropertySource
    static void configureProperties(
            DynamicPropertyRegistry registry
    ) {

        registry.add(
                "spring.datasource.url",
                POSTGRES::getJdbcUrl
        );

        registry.add(
                "spring.datasource.username",
                POSTGRES::getUsername
        );

        registry.add(
                "spring.datasource.password",
                POSTGRES::getPassword
        );

        // Registrar aqui o TestJwtKeys existente,
        // utilizando o mesmo import dos demais
        // testes de integração do projeto.
        TestJwtKeys.register(registry);
    }

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private SecurityAuditOutboxRepositoryPort repository;

    @Autowired
    private SecurityAuditOutboxApplicationService applicationService;

    private TransactionTemplate transactions;

    private SecurityAuditOutboxWorker worker;

    private SecurityAuditOutboxPolicy policy;

    @BeforeEach
    void setUp() {

        transactions =
                new TransactionTemplate(transactionManager);

        policy = new SecurityAuditOutboxPolicy(
                1,
                3,
                Duration.ofSeconds(5),
                Duration.ofMinutes(15)
        );

        worker = new SecurityAuditOutboxWorker(
                repository,
                policy,
                transactionManager
        );

        // Banco descartável e exclusivo desta suíte.
        jdbc.update("DELETE FROM security_audit_outbox");

        jdbc.update("DELETE FROM security_audit_events");
    }

    // ==========================================
    // OUT01 - ENFILEIRAMENTO
    // ==========================================

    @Test
    void shouldPersistPendingEventInsideTransaction() {

        SecurityAuditEvent event = newEvent();

        transactions.executeWithoutResult(
                status -> applicationService.enqueue(event)
        );

        assertEquals("PENDING", status(event.id()));

        assertEquals(0, attempts(event.id()));

        assertEquals(1, outboxCount(event.id()));

        assertEquals(0, auditCount(event.id()));

        assertEquals(
                1L,
                count(
                        """
                                SELECT COUNT(*)
                                FROM security_audit_outbox
                                WHERE id = ?
                                  AND occurred_at = created_at
                                  AND created_at = next_attempt_at
                                  AND processed_at IS NULL
                                  AND last_error_code IS NULL
                                """,
                        event.id()
                )
        );
    }

    // ==========================================
    // OUT02 - ROLLBACK DO ENFILEIRAMENTO
    // ==========================================

    @Test
    void shouldRollbackEnqueueWithBusinessTransaction() {

        SecurityAuditEvent event = newEvent();

        transactions.executeWithoutResult(status -> {

            applicationService.enqueue(event);

            assertEquals(1, outboxCount(event.id()));

            status.setRollbackOnly();
        });

        assertEquals(0, outboxCount(event.id()));

        assertEquals(0, auditCount(event.id()));
    }

    @Test
    void shouldRejectEnqueueWithoutTransaction() {

        SecurityAuditEvent event = newEvent();

        assertThrows(
                IllegalTransactionStateException.class,
                () -> repository.enqueue(event, 3)
        );

        assertEquals(0, outboxCount(event.id()));
    }

    // ==========================================
    // OUT03 - PROCESSAMENTO
    // ==========================================

    @Test
    void shouldProcessPendingEvent() {

        SecurityAuditEvent event = enqueue(3);

        assertEquals(1, worker.process());

        assertEquals("PROCESSED", status(event.id()));

        assertEquals(1, attempts(event.id()));

        assertEquals(1, auditCount(event.id()));

        assertEquals(
                1L,
                count(
                        """
                                SELECT COUNT(*)
                                FROM security_audit_outbox
                                WHERE id = ?
                                  AND processed_at IS NOT NULL
                                  AND next_attempt_at IS NULL
                                  AND last_error_code IS NULL
                                """,
                        event.id()
                )
        );

        assertEquals(0, worker.process());
    }

    // ==========================================
    // OUT04 - UUID E CONTEÚDO ORIGINAL
    // ==========================================

    @Test
    void shouldPreserveOriginalEventIdentityAndPayload() {

        SecurityAuditEvent event = enqueue(3);

        assertEquals(1, worker.process());

        assertEquals(
                1L,
                count(
                        """
                                SELECT COUNT(*)
                                FROM security_audit_events a
                                JOIN security_audit_outbox o
                                  ON o.id = a.id
                                WHERE a.id = ?
                                  AND a.user_id
                                      IS NOT DISTINCT FROM o.user_id
                                  AND a.tenant_id
                                      IS NOT DISTINCT FROM o.tenant_id
                                  AND a.event_type = o.event_type
                                  AND a.outcome = o.outcome
                                  AND a.ip_address
                                      IS NOT DISTINCT FROM o.ip_address
                                  AND a.user_agent
                                      IS NOT DISTINCT FROM o.user_agent
                                """,
                        event.id()
                )
        );
    }

    // ==========================================
    // OUT05 - HORÁRIO ORIGINAL
    // ==========================================

    @Test
    void shouldPreserveOriginalOccurrenceTime() {

        SecurityAuditEvent event = enqueue(3);

        OffsetDateTime occurredAt =
                jdbc.queryForObject(
                        """
                                SELECT occurred_at
                                FROM security_audit_outbox
                                WHERE id = ?
                                """,
                        OffsetDateTime.class,
                        event.id()
                );

        assertEquals(1, worker.process());

        OffsetDateTime auditCreatedAt =
                jdbc.queryForObject(
                        """
                                SELECT created_at
                                FROM security_audit_events
                                WHERE id = ?
                                """,
                        OffsetDateTime.class,
                        event.id()
                );

        assertNotNull(occurredAt);

        assertNotNull(auditCreatedAt);

        assertEquals(
                occurredAt.toInstant(),
                auditCreatedAt.toInstant()
        );
    }

    // ==========================================
    // OUT06 - IDEMPOTÊNCIA
    // ==========================================

    @Test
    void shouldAcceptIdenticalPreviouslyDeliveredEvent() {

        SecurityAuditEvent event = enqueue(3);

        insertIdenticalAudit(event.id());

        assertEquals(1, worker.process());

        assertEquals("PROCESSED", status(event.id()));

        assertEquals(1, auditCount(event.id()));

        assertEquals(1, attempts(event.id()));

        assertEquals(0, worker.process());
    }

    // ==========================================
    // OUT07 - CONFLITO DE UUID
    // ==========================================

    @Test
    void shouldRejectExistingEventWithDifferentPayload() {

        SecurityAuditEvent event = enqueue(3);

        insertIdenticalAudit(event.id());

        jdbc.update(
                """
                        UPDATE security_audit_events
                        SET user_agent = 'Different payload'
                        WHERE id = ?
                        """,
                event.id()
        );

        assertEquals(1, worker.process());

        assertEquals("RETRY", status(event.id()));

        assertEquals(1, attempts(event.id()));

        assertEquals(
                "AUDIT_EVENT_CONFLICT",
                errorCode(event.id())
        );

        assertEquals(1, auditCount(event.id()));

        assertEquals(
                "Different payload",
                jdbc.queryForObject(
                        """
                                SELECT user_agent
                                FROM security_audit_events
                                WHERE id = ?
                                """,
                        String.class,
                        event.id()
                )
        );
    }

    // ==========================================
    // OUT08 - FALHA SQL REAL / SAVEPOINT
    // ==========================================

    @Test
    void shouldRecoverFromRealSqlFailureUsingSavepoint() {

        SecurityAuditEvent event = enqueue(3);

        rejectAuditInsert(event.id());

        try {

            assertEquals(1, worker.process());

            assertEquals("RETRY", status(event.id()));

            assertEquals(1, attempts(event.id()));

            assertEquals(
                    "AUDIT_PERSISTENCE_FAILURE",
                    errorCode(event.id())
            );

            assertEquals(0, auditCount(event.id()));

        } finally {

            removeAuditRejection();
        }
    }

    // ==========================================
    // OUT09 - BACKOFF
    // ==========================================

    @Test
    void shouldScheduleRetryUsingDatabaseClock() {

        SecurityAuditEvent event = enqueue(3);

        rejectAuditInsert(event.id());

        try {

            OffsetDateTime before =
                    databaseNow();

            assertEquals(1, worker.process());

            OffsetDateTime after =
                    databaseNow();

            OffsetDateTime nextAttempt =
                    nextAttemptAt(event.id());

            assertNotNull(nextAttempt);

            assertFalse(
                    nextAttempt.isBefore(
                            before.plusSeconds(5)
                    )
            );

            assertFalse(
                    nextAttempt.isAfter(
                            after.plusSeconds(5)
                    )
            );

            assertEquals("RETRY", status(event.id()));

        } finally {

            removeAuditRejection();
        }
    }

    // ==========================================
    // OUT10 - EVENTO AINDA NÃO ELEGÍVEL
    // ==========================================

    @Test
    void shouldNotProcessEventBeforeNextAttempt() {

        SecurityAuditEvent event = enqueue(3);

        jdbc.update(
                """
                        UPDATE security_audit_outbox
                        SET next_attempt_at =
                            statement_timestamp() + INTERVAL '1 hour'
                        WHERE id = ?
                        """,
                event.id()
        );

        assertEquals(0, worker.process());

        assertEquals("PENDING", status(event.id()));

        assertEquals(0, attempts(event.id()));

        assertEquals(0, auditCount(event.id()));
    }

    // ==========================================
    // OUT11 - RECUPERAÇÃO
    // ==========================================

    @Test
    void shouldDeliverEventAfterTemporaryFailure() {

        SecurityAuditEvent event = enqueue(3);

        rejectAuditInsert(event.id());

        try {

            assertEquals(1, worker.process());

            assertEquals("RETRY", status(event.id()));

        } finally {

            removeAuditRejection();
        }

        makeDue(event.id());

        assertEquals(1, worker.process());

        assertEquals("PROCESSED", status(event.id()));

        assertEquals(2, attempts(event.id()));

        assertEquals(1, auditCount(event.id()));

        assertNull(errorCode(event.id()));

        assertNull(nextAttemptAt(event.id()));
    }

    // ==========================================
    // OUT12 - LIMITE DE TENTATIVAS
    // ==========================================

    @Test
    void shouldMarkEventFailedAfterMaximumAttempts() {

        SecurityAuditEvent event = enqueue(3);

        rejectAuditInsert(event.id());

        try {

            for (int attempt = 1;
                 attempt <= 3;
                 attempt++) {

                makeDue(event.id());

                assertEquals(1, worker.process());

                assertEquals(
                        attempt,
                        attempts(event.id())
                );

                assertEquals(
                        attempt == 3 ? "FAILED" : "RETRY",
                        status(event.id())
                );
            }

            assertEquals(0, worker.process());

            assertEquals(0, auditCount(event.id()));

            assertNull(nextAttemptAt(event.id()));

            assertEquals(
                    "AUDIT_PERSISTENCE_FAILURE",
                    errorCode(event.id())
            );

        } finally {

            removeAuditRejection();
        }
    }

    @Test
    void shouldRespectMaximumAttemptsStoredInEvent() {

        SecurityAuditEvent event = enqueue(1);

        rejectAuditInsert(event.id());

        try {

            assertEquals(1, worker.process());

            assertEquals("FAILED", status(event.id()));

            assertEquals(1, attempts(event.id()));

            assertEquals(0, auditCount(event.id()));

        } finally {

            removeAuditRejection();
        }
    }

    // ==========================================
    // OUT13 - ROLLBACK ATÔMICO DA ENTREGA
    // ==========================================

    @Test
    void shouldRollbackAuditAndOutboxUpdateTogether() {

        SecurityAuditEvent event = enqueue(3);

        transactions.executeWithoutResult(status -> {

            assertTrue(repository.processNext(policy));

            assertEquals(1, auditCount(event.id()));

            assertEquals(
                    "PROCESSED",
                    status(event.id())
            );

            status.setRollbackOnly();
        });

        assertEquals(0, auditCount(event.id()));

        assertEquals("PENDING", status(event.id()));

        assertEquals(0, attempts(event.id()));

        assertEquals(1, worker.process());

        assertEquals("PROCESSED", status(event.id()));

        assertEquals(1, auditCount(event.id()));
    }

    // ==========================================
    // OUT14 - EVENTOS DISTINTOS
    // ==========================================

    @Test
    void shouldProcessDifferentEventsConcurrently()
            throws Exception {

        SecurityAuditEvent first = enqueue(3);

        SecurityAuditEvent second = enqueue(3);

        executeConcurrentProcessing(
                first.id(),
                1
        );

        assertEquals(
                "PROCESSED",
                status(first.id())
        );

        assertEquals(
                "PROCESSED",
                status(second.id())
        );

        assertEquals(1, auditCount(first.id()));

        assertEquals(1, auditCount(second.id()));

        assertEquals(1, attempts(first.id()));

        assertEquals(1, attempts(second.id()));
    }

    // ==========================================
    // OUT15 - MESMO EVENTO
    // ==========================================

    @Test
    void shouldSkipEventLockedByAnotherTransaction()
            throws Exception {

        SecurityAuditEvent event = enqueue(3);

        executeConcurrentProcessing(
                event.id(),
                0
        );

        assertEquals("PROCESSED", status(event.id()));

        assertEquals(1, auditCount(event.id()));

        assertEquals(1, attempts(event.id()));

        assertEquals(0, worker.process());
    }

    // ==========================================
    // SUPORTE A CONCORRÊNCIA
    // ==========================================

    private void executeConcurrentProcessing(
            UUID lockedEventId,
            int expectedSecondWorkerResult
    ) throws Exception {

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        CountDownLatch locked =
                new CountDownLatch(1);

        CountDownLatch release =
                new CountDownLatch(1);

        try {

            Future<?> first = executor.submit(
                    () -> transactions.executeWithoutResult(
                            status -> {

                                jdbc.queryForObject(
                                        """
                                                SELECT id
                                                FROM security_audit_outbox
                                                WHERE id = ?
                                                FOR UPDATE
                                                """,
                                        UUID.class,
                                        lockedEventId
                                );

                                locked.countDown();

                                await(release);

                                assertTrue(
                                        repository.processNext(
                                                policy
                                        )
                                );
                            }
                    )
            );

            assertTrue(
                    locked.await(
                            15,
                            TimeUnit.SECONDS
                    ),
                    "Primeira transação não adquiriu o bloqueio."
            );

            Future<Integer> second =
                    executor.submit(worker::process);

            try {

                assertEquals(
                        expectedSecondWorkerResult,
                        second.get(
                                15,
                                TimeUnit.SECONDS
                        ).intValue()
                );

            } finally {

                release.countDown();
            }

            first.get(
                    15,
                    TimeUnit.SECONDS
            );

        } finally {

            release.countDown();

            executor.shutdownNow();

            assertTrue(
                    executor.awaitTermination(
                            20,
                            TimeUnit.SECONDS
                    )
            );
        }
    }

    private void await(CountDownLatch latch) {

        try {

            if (!latch.await(
                    30,
                    TimeUnit.SECONDS
            )) {

                throw new IllegalStateException(
                        "Timeout aguardando liberação."
                );
            }

        } catch (InterruptedException exception) {

            Thread.currentThread().interrupt();

            throw new IllegalStateException(
                    "Execução interrompida.",
                    exception
            );
        }
    }

    // ==========================================
    // SUPORTE A FALHAS SQL REAIS
    // ==========================================

    private void rejectAuditInsert(UUID eventId) {

        jdbc.execute(
                """
                        ALTER TABLE security_audit_events
                        ADD CONSTRAINT ck_test_reject_audit_event
                        CHECK (id <> '%s'::uuid)
                        """.formatted(eventId)
        );
    }

    private void removeAuditRejection() {

        jdbc.execute(
                """
                        ALTER TABLE security_audit_events
                        DROP CONSTRAINT IF EXISTS
                            ck_test_reject_audit_event
                        """
        );
    }

    // ==========================================
    // FIXTURES
    // ==========================================

    private SecurityAuditEvent newEvent() {

        return new SecurityAuditEvent(
                UUID.randomUUID(),
                null,
                null,
                SecurityAuditEventType.LOGOUT_SUCCESS,
                SecurityAuditOutcome.SUCCESS,
                "192.0.2.10",
                "SpaFlow-Outbox-Integration-Test"
        );
    }

    private SecurityAuditEvent enqueue(
            int maxAttempts
    ) {

        SecurityAuditEvent event = newEvent();

        transactions.executeWithoutResult(
                status -> repository.enqueue(
                        event,
                        maxAttempts
                )
        );

        return event;
    }

    private void insertIdenticalAudit(UUID eventId) {

        assertEquals(
                1,
                jdbc.update(
                        """
                                INSERT INTO security_audit_events (
                                    id,
                                    user_id,
                                    tenant_id,
                                    event_type,
                                    outcome,
                                    ip_address,
                                    user_agent,
                                    created_at
                                )
                                SELECT
                                    id,
                                    user_id,
                                    tenant_id,
                                    event_type,
                                    outcome,
                                    ip_address,
                                    user_agent,
                                    occurred_at
                                FROM security_audit_outbox
                                WHERE id = ?
                                """,
                        eventId
                )
        );
    }

    private void makeDue(UUID eventId) {

        assertEquals(
                1,
                jdbc.update(
                        """
                                UPDATE security_audit_outbox
                                SET next_attempt_at = created_at
                                WHERE id = ?
                                  AND status IN ('PENDING', 'RETRY')
                                """,
                        eventId
                )
        );
    }

    // ==========================================
    // CONSULTAS AUXILIARES
    // ==========================================

    private String status(UUID eventId) {

        return jdbc.queryForObject(
                """
                        SELECT status
                        FROM security_audit_outbox
                        WHERE id = ?
                        """,
                String.class,
                eventId
        );
    }

    private int attempts(UUID eventId) {

        Integer value = jdbc.queryForObject(
                """
                        SELECT attempts
                        FROM security_audit_outbox
                        WHERE id = ?
                        """,
                Integer.class,
                eventId
        );

        assertNotNull(value);

        return value;
    }

    private String errorCode(UUID eventId) {

        return jdbc.queryForObject(
                """
                        SELECT last_error_code
                        FROM security_audit_outbox
                        WHERE id = ?
                        """,
                String.class,
                eventId
        );
    }

    private OffsetDateTime nextAttemptAt(
            UUID eventId
    ) {

        return jdbc.queryForObject(
                """
                        SELECT next_attempt_at
                        FROM security_audit_outbox
                        WHERE id = ?
                        """,
                OffsetDateTime.class,
                eventId
        );
    }

    private OffsetDateTime databaseNow() {

        return jdbc.queryForObject(
                "SELECT clock_timestamp()",
                OffsetDateTime.class
        );
    }

    private long outboxCount(UUID eventId) {

        return count(
                """
                        SELECT COUNT(*)
                        FROM security_audit_outbox
                        WHERE id = ?
                        """,
                eventId
        );
    }

    private long auditCount(UUID eventId) {

        return count(
                """
                        SELECT COUNT(*)
                        FROM security_audit_events
                        WHERE id = ?
                        """,
                eventId
        );
    }

    private long count(
            String sql,
            Object... args
    ) {

        Long value = jdbc.queryForObject(
                sql,
                Long.class,
                args
        );

        assertNotNull(value);

        return value;
    }
}
