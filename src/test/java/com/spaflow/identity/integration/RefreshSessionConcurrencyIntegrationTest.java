package com.spaflow.identity.integration;

import com.spaflow.booking.support.PostgresConcurrencyTestSupport;
import com.spaflow.identity.application.exception.InvalidRefreshSessionException;
import com.spaflow.identity.application.port.in.RevokeRefreshSessionUseCase;
import com.spaflow.identity.application.port.in.RotateRefreshTokenUseCase;
import com.spaflow.identity.application.port.in.RotatedRefreshToken;
import com.spaflow.identity.application.port.out.*;
import com.spaflow.identity.domain.model.RefreshSession;
import com.spaflow.identity.domain.model.RefreshSessionPolicy;
import com.spaflow.identity.domain.model.TenantMembership;
import com.spaflow.identity.domain.model.TenantRole;
import com.spaflow.shared.support.TestJwtKeys;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@SpringBootTest(properties = {
        "spaflow.security.audit.outbox.scheduler-enabled=false",
        "spaflow.public-booking.verification.outbox.enabled=false"
})
@Testcontainers
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.AFTER_CLASS
)
class RefreshSessionConcurrencyIntegrationTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(15);

    @Container
    static PostgreSQLContainer<?> postgres =
            new PostgreSQLContainer<>("postgres:17")
                    .withDatabaseName("spaflow_test")
                    .withUsername("spaflow_test")
                    .withPassword("spaflow_test");

    @DynamicPropertySource
    static void databaseProperties(
            DynamicPropertyRegistry registry
    ) {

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
    private JdbcTemplate jdbc;

    @Autowired
    private TransactionTemplate transactions;

    @Autowired
    private RefreshSessionRepositoryPort sessionRepository;

    @Autowired
    private RefreshSessionFamilyRepositoryPort familyRepository;

    @Autowired
    private RefreshTokenGeneratorPort tokenGenerator;

    @Autowired
    private TenantMembershipRepositoryPort membershipRepository;

    @Autowired
    private RotateRefreshTokenUseCase rotateUseCase;

    @Autowired
    private RevokeRefreshSessionUseCase revokeUseCase;

    @MockitoSpyBean
    private Clock clock;

    @Autowired
    private RefreshSessionPolicy sessionPolicy;

    @MockitoSpyBean
    private AccessTokenPort accessTokenPort;

    // ==========================================
    // CON01 - DOIS REFRESHES DO MESMO TOKEN
    // ==========================================

    @Test
    void shouldRevokeFamilyAfterConcurrentTokenReuse()
            throws Exception {

        Fixture fixture = createFixture();

        ConcurrentResult<RotatedRefreshToken, Boolean> result =
                executeOrdered(
                        fixture.familyId(),
                        () -> rotateUseCase.rotate(
                                fixture.rawToken()
                        ),
                        () -> rejected(
                                fixture.rawToken()
                        )
                );

        assertNotNull(result.first());
        assertTrue(result.second());

        assertRevokedFamily(
                fixture,
                "REUSE_DETECTED",
                2
        );

        assertSuccessor(
                fixture,
                result.first().refreshToken()
        );

        assertThrows(
                InvalidRefreshSessionException.class,
                () -> rotateUseCase.rotate(
                        result.first().refreshToken()
                )
        );

        assertEquals(
                1L,
                outboxCount(
                        fixture,
                        "REFRESH_REUSE_DETECTED"
                )
        );

        assertEquals(
                1L,
                outboxCount(
                        fixture,
                        "SESSION_FAMILY_REVOKED"
                )
        );
    }

    // ==========================================
    // CON02-A - REFRESH ANTES DO LOGOUT
    // ==========================================

    @Test
    void shouldRevokeReplacementWhenRefreshWinsBeforeLogout()
            throws Exception {

        Fixture fixture = createFixture();

        ConcurrentResult<RotatedRefreshToken, Boolean> result =
                executeOrdered(
                        fixture.familyId(),
                        () -> rotateUseCase.rotate(
                                fixture.rawToken()
                        ),
                        () -> logout(fixture.rawToken())
                );

        assertNotNull(result.first());
        assertTrue(result.second());

        assertRevokedFamily(
                fixture,
                "LOGOUT",
                2
        );

        assertSuccessor(
                fixture,
                result.first().refreshToken()
        );

        assertThrows(
                InvalidRefreshSessionException.class,
                () -> rotateUseCase.rotate(
                        result.first().refreshToken()
                )
        );

        assertLogoutAudit(fixture);
    }

    // ==========================================
    // CON02-B - LOGOUT ANTES DO REFRESH
    // ==========================================

    @Test
    void shouldRejectRefreshWhenLogoutWinsFirst()
            throws Exception {

        Fixture fixture = createFixture();

        ConcurrentResult<Boolean, Boolean> result =
                executeOrdered(
                        fixture.familyId(),
                        () -> logout(fixture.rawToken()),
                        () -> rejected(fixture.rawToken())
                );

        assertTrue(result.first());
        assertTrue(result.second());

        assertRevokedFamily(
                fixture,
                "LOGOUT",
                1
        );

        assertNull(
                findSession(
                        fixture.rawToken()
                ).replacedBySessionId()
        );

        assertLogoutAudit(fixture);
    }

    // ==========================================
    // CON03 - DOIS LOGOUTS SIMULTÂNEOS
    // ==========================================

    @Test
    void shouldNotDuplicateConcurrentLogoutEvents()
            throws Exception {

        Fixture fixture = createFixture();

        ConcurrentResult<Boolean, Boolean> result =
                executeOrdered(
                        fixture.familyId(),
                        () -> logout(fixture.rawToken()),
                        () -> logout(fixture.rawToken())
                );

        assertTrue(result.first());
        assertTrue(result.second());

        assertRevokedFamily(
                fixture,
                "LOGOUT",
                1
        );

        assertLogoutAudit(fixture);
    }

    // ==========================================
    // CON04 - FAMÍLIAS INDEPENDENTES
    // MESMO USUÁRIO E MESMO TENANT
    // ==========================================

    @Test
    void shouldRotateIndependentFamiliesWithoutBlocking()
            throws Exception {

        Fixture first = createFixture();

        Fixture second = createFamily(
                first.tenantId(),
                first.userId()
        );

        RotatedRefreshToken rotated =
                executeWhileFamilyLocked(
                        first.familyId(),
                        () -> rotateUseCase.rotate(
                                second.rawToken()
                        )
                );

        assertNotNull(rotated);

        assertActiveFamily(first, 1);
        assertActiveFamily(second, 2);

        assertSuccessor(
                second,
                rotated.refreshToken()
        );

        revokeUseCase.revoke(first.rawToken());

        assertRevokedFamily(
                first,
                "LOGOUT",
                1
        );

        assertActiveFamily(second, 2);

        RotatedRefreshToken next =
                rotateUseCase.rotate(
                        rotated.refreshToken()
                );

        assertNotNull(next);
        assertActiveFamily(second, 3);
    }

    // ==========================================
    // CON05 - TENANTS INDEPENDENTES
    // ==========================================

    @Test
    void shouldRotateAnotherTenantWhileFirstTenantIsLocked()
            throws Exception {

        Fixture tenantA = createFixture();
        Fixture tenantB = createFixture();

        RotatedRefreshToken rotated =
                executeWhileFamilyLocked(
                        tenantA.familyId(),
                        () -> rotateUseCase.rotate(
                                tenantB.rawToken()
                        )
                );

        assertNotNull(rotated);

        assertEquals(
                tenantB.tenantId(),
                rotated.identity().tenantId()
        );

        assertEquals(
                tenantB.userId(),
                rotated.identity().userId()
        );

        assertActiveFamily(tenantA, 1);
        assertActiveFamily(tenantB, 2);

        revokeUseCase.revoke(tenantA.rawToken());

        assertRevokedFamily(
                tenantA,
                "LOGOUT",
                1
        );

        assertActiveFamily(tenantB, 2);

        assertSuccessor(
                tenantB,
                rotated.refreshToken()
        );
    }

    // ==========================================
    // CON06 - REUTILIZAÇÃO CONCORRENTE
    // DE ‘TOKEN’ JÁ ROTACIONADO
    // ==========================================

    @Test
    void shouldRevokeFamilyOnlyOnceWhenOldTokenIsReusedConcurrently()
            throws Exception {

        Fixture fixture = createFixture();

        RotatedRefreshToken rotated =
                rotateUseCase.rotate(
                        fixture.rawToken()
                );

        // A primeira rejeição deve concluir a sua própria
        // transação antes de liberar a segunda operação.
        executeConcurrentReuse(fixture);

        assertRevokedFamily(
                fixture,
                "REUSE_DETECTED",
                2
        );

        assertThrows(
                InvalidRefreshSessionException.class,
                () -> rotateUseCase.rotate(
                        rotated.refreshToken()
                )
        );

        assertEquals(
                1L,
                outboxCount(
                        fixture,
                        "REFRESH_REUSE_DETECTED"
                )
        );

        assertEquals(
                1L,
                outboxCount(
                        fixture,
                        "SESSION_FAMILY_REVOKED"
                )
        );
    }

    // ==========================================
    // CON07 - ROLLBACK DURANTE EMISSÃO JWT
    // ==========================================

    @Test
    void shouldRollbackRefreshWhenJwtIssuanceFails() {

        Fixture fixture = createFixture();

        doThrow(
                new IllegalStateException(
                        "Falha simulada na emissão JWT."
                )
        ).when(accessTokenPort).issue(any());

        try {

            assertThrows(
                    IllegalStateException.class,
                    () -> rotateUseCase.rotate(
                            fixture.rawToken()
                    )
            );

            assertActiveFamily(fixture, 1);

            RefreshSession original =
                    findSession(fixture.rawToken());

            assertNull(original.revokedAt());
            assertNull(original.replacedBySessionId());

            assertEquals(
                    0L,
                    auditCount(
                            fixture,
                            "REFRESH_SUCCESS"
                    )
            );

        } finally {

            reset(accessTokenPort);
        }

        RotatedRefreshToken recovered =
                rotateUseCase.rotate(
                        fixture.rawToken()
                );

        assertNotNull(recovered);

        assertActiveFamily(fixture, 2);

        assertSuccessor(
                fixture,
                recovered.refreshToken()
        );

        assertEquals(
                1L,
                auditCount(
                        fixture,
                        "REFRESH_SUCCESS"
                )
        );
    }

    // ==========================================
// CON09-A - EXPIRAÇÃO DA SESSÃO DURANTE LOCK
// ==========================================

    @Test
    void shouldRejectSessionThatExpiresWhileWaitingForFamilyLock()
            throws Exception {

        Fixture fixture = createFixture();

        RefreshSession original =
                findSession(fixture.rawToken());

        assertExpirationWhileWaiting(
                fixture,
                original.expiresAt(),
                "REFRESH_SESSION_EXPIRED"
        );
    }

// ==========================================
// CON09-B - EXPIRAÇÃO ABSOLUTA DA FAMÍLIA
// DURANTE LOCK
// ==========================================

    @Test
    void shouldRejectFamilyThatExpiresWhileWaitingForFamilyLock()
            throws Exception {

        Fixture fixture = createFixture();

        RefreshSession original =
                findSession(fixture.rawToken());

        Instant familyExpiration =
                sessionPolicy.familyExpiresAt(
                        original.createdAt()
                );

        assertExpirationWhileWaiting(
                fixture,
                familyExpiration,
                "REFRESH_FAMILY_EXPIRED"
        );
    }

    // ==========================================
    // SUPORTE À CONCORRÊNCIA ORDENADA
    // ==========================================

    private <A, B> ConcurrentResult<A, B> executeOrdered(
            UUID familyId,
            Callable<A> firstOperation,
            Callable<B> secondOperation
    ) throws Exception {

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        CompletableFuture<Integer> blockerPid =
                new CompletableFuture<>();

        CountDownLatch release =
                new CountDownLatch(1);

        try {

            Future<A> first = executor.submit(
                    () -> transactions.execute(status -> {

                        configureTransaction();

                        familyRepository
                                .findByIdForUpdate(familyId)
                                .orElseThrow();

                        A result = call(firstOperation);

                        blockerPid.complete(
                                PostgresConcurrencyTestSupport
                                        .currentBackendPid(jdbc)
                        );

                        PostgresConcurrencyTestSupport.awaitLatch(
                                release,
                                Duration.ofSeconds(30)
                        );

                        return result;
                    })
            );

            int pid = blockerPid.get(
                    15,
                    TimeUnit.SECONDS
            );

            Future<B> second =
                    executor.submit(secondOperation);

            try {

                PostgresConcurrencyTestSupport
                        .awaitBlockedSessions(
                                jdbc,
                                pid,
                                1,
                                TIMEOUT
                        );

            } finally {

                release.countDown();
            }

            return new ConcurrentResult<>(
                    first.get(30, TimeUnit.SECONDS),
                    second.get(30, TimeUnit.SECONDS)
            );

        } finally {

            release.countDown();
            shutdown(executor);
        }
    }

    // ==========================================
    // OPERAÇÕES EM FAMÍLIAS INDEPENDENTES
    // ==========================================

    private <T> T executeWhileFamilyLocked(
            UUID familyId,
            Callable<T> operation
    ) throws Exception {

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        CountDownLatch locked =
                new CountDownLatch(1);

        CountDownLatch release =
                new CountDownLatch(1);

        try {

            Future<?> blocker = executor.submit(
                    () -> transactions.executeWithoutResult(
                            status -> {

                                configureTransaction();

                                familyRepository
                                        .findByIdForUpdate(familyId)
                                        .orElseThrow();

                                locked.countDown();

                                PostgresConcurrencyTestSupport
                                        .awaitLatch(
                                                release,
                                                Duration.ofSeconds(30)
                                        );
                            }
                    )
            );

            assertTrue(
                    locked.await(15, TimeUnit.SECONDS)
            );

            Future<T> independent =
                    executor.submit(operation);

            T result;

            try {

                // Deve concluir enquanto a primeira
                // família continua bloqueada.
                result = independent.get(
                        15,
                        TimeUnit.SECONDS
                );

            } finally {

                release.countDown();
            }

            blocker.get(30, TimeUnit.SECONDS);

            return result;

        } finally {

            release.countDown();
            shutdown(executor);
        }
    }

    // ==========================================
    // REUTILIZAÇÃO COM CONTENÇÃO REAL
    // ==========================================

    private void executeConcurrentReuse(
            Fixture fixture
    ) throws Exception {

        ExecutorService executor =
                Executors.newFixedThreadPool(3);

        CompletableFuture<Integer> blockerPid =
                new CompletableFuture<>();

        CountDownLatch release =
                new CountDownLatch(1);

        try {

            Future<?> blocker = executor.submit(
                    () -> transactions.executeWithoutResult(
                            status -> {

                                configureTransaction();

                                familyRepository
                                        .findByIdForUpdate(
                                                fixture.familyId()
                                        )
                                        .orElseThrow();

                                blockerPid.complete(
                                        PostgresConcurrencyTestSupport
                                                .currentBackendPid(jdbc)
                                );

                                PostgresConcurrencyTestSupport
                                        .awaitLatch(
                                                release,
                                                Duration.ofSeconds(30)
                                        );
                            }
                    )
            );

            int pid = blockerPid.get(
                    15,
                    TimeUnit.SECONDS
            );

            Future<Boolean> first = executor.submit(
                    () -> rejected(fixture.rawToken())
            );

            Future<Boolean> second = executor.submit(
                    () -> rejected(fixture.rawToken())
            );

            try {

                PostgresConcurrencyTestSupport
                        .awaitBlockedSessions(
                                jdbc,
                                pid,
                                2,
                                TIMEOUT
                        );

            } finally {

                release.countDown();
            }

            blocker.get(30, TimeUnit.SECONDS);

            assertTrue(
                    first.get(30, TimeUnit.SECONDS)
            );

            assertTrue(
                    second.get(30, TimeUnit.SECONDS)
            );

        } finally {

            release.countDown();
            shutdown(executor);
        }
    }

    // ==========================================
    // FIXTURES
    // ==========================================

    private Fixture createFixture() {

        UUID tenantId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();

        jdbc.update("""
                        INSERT INTO tenants (
                            id,
                            name,
                            slug,
                            status,
                            timezone
                        )
                        VALUES (?, ?, ?, ?, ?)
                        """,
                tenantId,
                "Spa de Concorrência",
                "spa-concurrency-" + tenantId,
                "ACTIVE",
                "America/Sao_Paulo"
        );

        jdbc.update("""
                        INSERT INTO users (
                            id,
                            email,
                            password_hash,
                            full_name,
                            status,
                            email_verified_at
                        )
                        VALUES (?, ?, ?, ?, ?, now())
                        """,
                userId,
                "concurrency-" + userId + "@spaflow.test",
                "hash-ficticio-apenas-para-teste",
                "Usuário de Concorrência",
                "ACTIVE"
        );

        membershipRepository.save(
                TenantMembership.create(
                        tenantId,
                        userId,
                        TenantRole.TENANT_ADMIN
                )
        );

        return createFamily(tenantId, userId);
    }

    private Fixture createFamily(
            UUID tenantId,
            UUID userId
    ) {

        UUID familyId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();

        Instant now = Instant.now()
                .truncatedTo(ChronoUnit.MICROS);

        String rawToken = tokenGenerator.generate();

        String tokenHash =
                tokenGenerator.hash(rawToken);

        transactions.executeWithoutResult(status -> {

            jdbc.update("""
                            INSERT INTO refresh_session_families (
                                id,
                                user_id,
                                tenant_id,
                                created_at
                            )
                            VALUES (?, ?, ?, ?)
                            """,
                    familyId,
                    userId,
                    tenantId,
                    OffsetDateTime.ofInstant(
                            now,
                            ZoneOffset.UTC
                    )
            );

            sessionRepository.save(
                    new RefreshSession(
                            sessionId,
                            familyId,
                            userId,
                            tenantId,
                            tokenHash,
                            now,
                            now.plusSeconds(3600),
                            null,
                            null
                    )
            );
        });

        return new Fixture(
                tenantId,
                userId,
                familyId,
                sessionId,
                rawToken
        );
    }

    // ==========================================
    // ASSERTIONS DE INTEGRIDADE
    // ==========================================

    private void assertRevokedFamily(
            Fixture fixture,
            String reason,
            long expectedSessions
    ) {

        assertEquals(
                reason,
                jdbc.queryForObject("""
                                SELECT revocation_reason
                                FROM refresh_session_families
                                WHERE id = ?
                                """,
                        String.class,
                        fixture.familyId()
                )
        );

        assertEquals(
                1L,
                count("""
                                SELECT COUNT(*)
                                FROM refresh_session_families
                                WHERE id = ?
                                  AND revoked_at IS NOT NULL
                                """,
                        fixture.familyId()
                )
        );

        assertEquals(
                expectedSessions,
                sessionCount(fixture)
        );

        assertEquals(
                0L,
                unrevokedSessions(fixture)
        );

        assertSessionIntegrity(fixture);
    }

    private void assertActiveFamily(
            Fixture fixture,
            long expectedSessions
    ) {

        assertEquals(
                1L,
                count("""
                                SELECT COUNT(*)
                                FROM refresh_session_families
                                WHERE id = ?
                                  AND revoked_at IS NULL
                                  AND revocation_reason IS NULL
                                """,
                        fixture.familyId()
                )
        );

        assertEquals(
                expectedSessions,
                sessionCount(fixture)
        );

        assertEquals(
                1L,
                unrevokedSessions(fixture)
        );

        assertSessionIntegrity(fixture);
    }

    private void assertSessionIntegrity(
            Fixture fixture
    ) {

        assertEquals(
                0L,
                count("""
                                SELECT COUNT(*)
                                FROM refresh_sessions s
                                JOIN refresh_session_families f
                                  ON f.id = s.family_id
                                WHERE f.id = ?
                                  AND (
                                      s.user_id IS DISTINCT FROM f.user_id
                                      OR s.tenant_id IS DISTINCT FROM f.tenant_id
                                      OR s.expires_at <= s.created_at
                                      OR s.revoked_at < s.created_at
                                  )
                                """,
                        fixture.familyId()
                )
        );

        assertEquals(
                0L,
                count("""
                                SELECT COUNT(*)
                                FROM refresh_sessions s
                                LEFT JOIN refresh_sessions successor
                                  ON successor.id = s.replaced_by_session_id
                                WHERE s.family_id = ?
                                  AND s.replaced_by_session_id IS NOT NULL
                                  AND (
                                      successor.id IS NULL
                                      OR successor.family_id <> s.family_id
                                      OR successor.user_id <> s.user_id
                                      OR successor.tenant_id
                                          IS DISTINCT FROM s.tenant_id
                                      OR s.revoked_at IS NULL
                                      OR successor.id = s.id
                                  )
                                """,
                        fixture.familyId()
                )
        );
    }

    private void assertSuccessor(
            Fixture fixture,
            String replacementToken
    ) {

        RefreshSession original =
                findSession(fixture.rawToken());

        RefreshSession replacement =
                findSession(replacementToken);

        assertNotNull(original.revokedAt());

        assertEquals(
                replacement.id(),
                original.replacedBySessionId()
        );

        assertEquals(
                fixture.familyId(),
                replacement.familyId()
        );

        assertEquals(
                fixture.userId(),
                replacement.userId()
        );

        assertEquals(
                fixture.tenantId(),
                replacement.tenantId()
        );
    }

    private void assertLogoutAudit(
            Fixture fixture
    ) {

        assertEquals(
                1L,
                outboxCount(
                        fixture,
                        "LOGOUT_SUCCESS"
                )
        );

        assertEquals(
                1L,
                outboxCount(
                        fixture,
                        "SESSION_FAMILY_REVOKED"
                )
        );

        assertEquals(
                0L,
                outboxCount(
                        fixture,
                        "REFRESH_REUSE_DETECTED"
                )
        );
    }

    // ==========================================
    // CONSULTAS AUXILIARES
    // ==========================================

    private long sessionCount(Fixture fixture) {

        return count("""
                        SELECT COUNT(*)
                        FROM refresh_sessions
                        WHERE family_id = ?
                        """,
                fixture.familyId()
        );
    }

    private long unrevokedSessions(Fixture fixture) {

        return count("""
                        SELECT COUNT(*)
                        FROM refresh_sessions
                        WHERE family_id = ?
                          AND revoked_at IS NULL
                        """,
                fixture.familyId()
        );
    }

    private long outboxCount(
            Fixture fixture,
            String eventType
    ) {

        return count("""
                        SELECT COUNT(*)
                        FROM security_audit_outbox
                        WHERE tenant_id = ?
                          AND user_id = ?
                          AND event_type = ?
                        """,
                fixture.tenantId(),
                fixture.userId(),
                eventType
        );
    }

    private long auditCount(
            Fixture fixture,
            String eventType
    ) {

        return count("""
                        SELECT COUNT(*)
                        FROM security_audit_events
                        WHERE tenant_id = ?
                          AND user_id = ?
                          AND event_type = ?
                        """,
                fixture.tenantId(),
                fixture.userId(),
                eventType
        );
    }

    private long count(
            String sql,
            Object... arguments
    ) {

        Long result = jdbc.queryForObject(
                sql,
                Long.class,
                arguments
        );

        assertNotNull(result);

        return result;
    }

    private RefreshSession findSession(
            String rawToken
    ) {

        return sessionRepository
                .findByTokenHash(
                        tokenGenerator.hash(rawToken)
                )
                .orElseThrow();
    }

    private boolean rejected(String rawToken) {

        assertThrows(
                InvalidRefreshSessionException.class,
                () -> rotateUseCase.rotate(rawToken)
        );

        return true;
    }

    private boolean logout(String rawToken) {

        revokeUseCase.revoke(rawToken);

        return true;
    }

    private void configureTransaction() {

        jdbc.execute(
                "SET LOCAL lock_timeout = '20s'"
        );

        jdbc.execute(
                "SET LOCAL statement_timeout = '30s'"
        );
    }

    private static <T> T call(
            Callable<T> operation
    ) {

        try {

            return operation.call();

        } catch (RuntimeException | Error exception) {

            throw exception;

        } catch (Exception exception) {

            throw new IllegalStateException(exception);
        }
    }

    private static void shutdown(
            ExecutorService executor
    ) throws InterruptedException {

        executor.shutdownNow();

        assertTrue(
                executor.awaitTermination(
                        30,
                        TimeUnit.SECONDS
                ),
                "Executor não foi encerrado."
        );
    }

    private void assertExpirationWhileWaiting(
            Fixture fixture,
            Instant expiration,
            String expectedAuditEvent
    ) throws Exception {

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        CompletableFuture<Integer> blockerPid =
                new CompletableFuture<>();

        CountDownLatch release =
                new CountDownLatch(1);

        RefreshSession original =
                findSession(fixture.rawToken());

        Instant beforeExpiration =
                original.createdAt().plusSeconds(1);

        doReturn(beforeExpiration)
                .when(clock)
                .instant();

        try {

            assertTrue(
                    original.isActive(beforeExpiration)
            );

            assertFalse(
                    sessionPolicy.isFamilyExpired(
                            original.createdAt(),
                            beforeExpiration
                    )
            );

            Future<?> blocker = executor.submit(
                    () -> transactions.executeWithoutResult(
                            status -> {

                                configureTransaction();

                                familyRepository
                                        .findByIdForUpdate(
                                                fixture.familyId()
                                        )
                                        .orElseThrow();

                                blockerPid.complete(
                                        PostgresConcurrencyTestSupport
                                                .currentBackendPid(jdbc)
                                );

                                PostgresConcurrencyTestSupport
                                        .awaitLatch(
                                                release,
                                                Duration.ofSeconds(30)
                                        );
                            }
                    )
            );

            int pid = blockerPid.get(
                    15,
                    TimeUnit.SECONDS
            );

            Future<Boolean> refresh =
                    executor.submit(
                            () -> rejected(fixture.rawToken())
                    );

            try {

                PostgresConcurrencyTestSupport
                        .awaitBlockedSessions(
                                jdbc,
                                pid,
                                1,
                                TIMEOUT
                        );

                assertFalse(
                        refresh.isDone(),
                        "Refresh deveria aguardar o bloqueio."
                );

                // Avança o relógio somente após
                // comprovar a contenção no PostgreSQL.
                doReturn(expiration)
                        .when(clock)
                        .instant();

            } finally {

                release.countDown();
            }

            blocker.get(
                    30,
                    TimeUnit.SECONDS
            );

            assertTrue(
                    refresh.get(
                            30,
                            TimeUnit.SECONDS
                    )
            );

            // Nenhuma sessão sucessora deve ser criada.
            assertActiveFamily(fixture, 1);

            RefreshSession persisted =
                    findSession(fixture.rawToken());

            assertNull(persisted.revokedAt());

            assertNull(
                    persisted.replacedBySessionId()
            );

            assertEquals(
                    original.expiresAt(),
                    persisted.expiresAt()
            );

            assertEquals(
                    1L,
                    auditCount(
                            fixture,
                            expectedAuditEvent
                    )
            );

            assertEquals(
                    0L,
                    auditCount(
                            fixture,
                            "REFRESH_SUCCESS"
                    )
            );

            assertEquals(
                    0L,
                    outboxCount(
                            fixture,
                            "SESSION_FAMILY_REVOKED"
                    )
            );

            assertEquals(
                    0L,
                    outboxCount(
                            fixture,
                            "REFRESH_REUSE_DETECTED"
                    )
            );

        } finally {

            release.countDown();

            try {

                shutdown(executor);

            } finally {

                reset(clock);
            }
        }
    }

    private record ConcurrentResult<A, B>(
            A first,
            B second
    ) {
    }

    private record Fixture(
            UUID tenantId,
            UUID userId,
            UUID familyId,
            UUID sessionId,
            String rawToken
    ) {

        @Override
        public String toString() {

            return "Fixture[" +
                    "tenantId=" + tenantId +
                    ", userId=" + userId +
                    ", familyId=" + familyId +
                    ", sessionId=" + sessionId +
                    ", rawToken=REDACTED]";
        }
    }
}
