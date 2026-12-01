package com.spaflow.identity.integration;

import com.spaflow.identity.application.exception.InvalidRefreshSessionException;
import com.spaflow.identity.application.port.in.RotateRefreshTokenUseCase;
import com.spaflow.identity.application.port.in.RotatedRefreshToken;
import com.spaflow.identity.application.port.out.RefreshSessionRepositoryPort;
import com.spaflow.identity.application.port.out.RefreshTokenGeneratorPort;
import com.spaflow.identity.application.port.out.TenantMembershipRepositoryPort;
import com.spaflow.identity.domain.model.RefreshSession;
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
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Testcontainers
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.AFTER_CLASS
)
class RefreshSessionIntegrationTest {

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
    private RefreshSessionRepositoryPort sessionRepository;

    @Autowired
    private RefreshTokenGeneratorPort tokenGenerator;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private RotateRefreshTokenUseCase rotateRefreshTokenUseCase;

    @Autowired
    private TenantMembershipRepositoryPort membershipRepository;

    @Test
    void shouldPersistRefreshSession() {

        UUID userId = UUID.randomUUID();
        UUID tenantId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        UUID familyId = UUID.randomUUID();

        Instant now = Instant.now();

        // 1. Criar um tenant válido no banco de testes.
        jdbcTemplate.update("""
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
                "Spa de Teste",
                "spa-teste-" + tenantId,
                "ACTIVE",
                "America/Sao_Paulo"
        );

        // 2. Criar um usuário válido no banco de testes.
        jdbcTemplate.update("""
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
                "teste-" + userId + "@spaflow.test",
                "hash-ficticio-apenas-para-teste",
                "Usuário de Teste",
                "ACTIVE"
        );

        jdbcTemplate.update("""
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
                OffsetDateTime.ofInstant(now, ZoneOffset.UTC)
        );

        // 3. Gerar o token e seu hash SHA-256.
        String rawToken = tokenGenerator.generate();
        String tokenHash = tokenGenerator.hash(rawToken);

        // 4. Criar a sessão de domínio.
        RefreshSession session = new RefreshSession(
                sessionId,
                familyId,
                userId,
                tenantId,
                tokenHash,
                now,
                now.plusSeconds(3600),
                null,
                null
        );

        // 5. Persistir utilizando uma transação real.
        transactionTemplate.executeWithoutResult(status -> {
            sessionRepository.save(session);
        });

        // 6. Consultar a sessão persistida.
        RefreshSession persisted =
                sessionRepository.findByTokenHash(tokenHash)
                        .orElseThrow();

        // 7. Validar os campos recuperados.
        assertAll(
                () -> assertEquals(
                        sessionId,
                        persisted.id()
                ),
                () -> assertEquals(
                        familyId,
                        persisted.familyId()
                ),
                () -> assertEquals(
                        userId,
                        persisted.userId()
                ),
                () -> assertEquals(
                        tenantId,
                        persisted.tenantId()
                ),
                () -> assertEquals(
                        tokenHash,
                        persisted.tokenHash()
                ),
                () -> assertTrue(
                        persisted.isActive(Instant.now())
                )
        );

        // 8. Revogar a sessão usando o adapter real.
        Instant revokedAt = Instant.now()
                .truncatedTo(ChronoUnit.MICROS);

        transactionTemplate.executeWithoutResult(status -> {

            RefreshSession current = sessionRepository
                    .findByTokenHashForUpdate(tokenHash)
                    .orElseThrow();

            sessionRepository.save(
                    current.revoke(revokedAt, null)
            );
        });

        // 9. Consultar novamente após o commit.
        RefreshSession revokedSession = sessionRepository
                .findByTokenHash(tokenHash)
                .orElseThrow();

        // 10. Verificar a revogação persistida.
        assertAll(
                () -> assertEquals(
                        sessionId,
                        revokedSession.id()
                ),
                () -> assertEquals(
                        revokedAt,
                        revokedSession.revokedAt()
                ),
                () -> assertNull(
                        revokedSession.replacedBySessionId()
                ),
                () -> assertFalse(
                        revokedSession.isActive(Instant.now())
                )
        );
    }

    @Test
    void shouldFindSessionWithPessimisticLock() {

        String tokenHash = tokenGenerator.hash(
                tokenGenerator.generate()
        );

        RefreshSession result = transactionTemplate.execute(
                status -> sessionRepository
                        .findByTokenHashForUpdate(tokenHash)
                        .orElse(null)
        );

        assertNull(result);
    }

    @Test
    void shouldRevokeAllActiveSessionsFromFamily() {

        UUID tenantId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();

        UUID familyId = createTestFamily(
                tenantId,
                userId
        );

        Instant now = Instant.now()
                .truncatedTo(ChronoUnit.MICROS);

        String firstHash = tokenGenerator.hash(
                tokenGenerator.generate()
        );

        String secondHash = tokenGenerator.hash(
                tokenGenerator.generate()
        );

        RefreshSession firstSession = new RefreshSession(
                UUID.randomUUID(),
                familyId,
                userId,
                tenantId,
                firstHash,
                now,
                now.plusSeconds(3600),
                null,
                null
        );

        RefreshSession secondSession = new RefreshSession(
                UUID.randomUUID(),
                familyId,
                userId,
                tenantId,
                secondHash,
                now,
                now.plusSeconds(3600),
                null,
                null
        );

        transactionTemplate.executeWithoutResult(status -> {

            sessionRepository.save(firstSession);
            sessionRepository.save(secondSession);
        });

        Instant revokedAt = Instant.now()
                .truncatedTo(ChronoUnit.MICROS);

        Integer affectedRows = transactionTemplate.execute(
                status -> sessionRepository
                        .revokeActiveSessionsByFamilyId(
                                familyId,
                                revokedAt
                        )
        );

        assertNotNull(affectedRows);
        assertEquals(2, affectedRows);

        RefreshSession firstPersisted =
                sessionRepository.findByTokenHash(firstHash)
                        .orElseThrow();

        RefreshSession secondPersisted =
                sessionRepository.findByTokenHash(secondHash)
                        .orElseThrow();

        assertAll(
                () -> assertEquals(
                        revokedAt,
                        firstPersisted.revokedAt()
                ),
                () -> assertEquals(
                        revokedAt,
                        secondPersisted.revokedAt()
                ),
                () -> assertFalse(
                        firstPersisted.isActive(Instant.now())
                ),
                () -> assertFalse(
                        secondPersisted.isActive(Instant.now())
                )
        );
    }

    @Test
    void shouldNotRevokeAlreadyRevokedSessionsAgain() {

        UUID tenantId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();

        UUID familyId = createTestFamily(
                tenantId,
                userId
        );

        Instant now = Instant.now()
                .truncatedTo(ChronoUnit.MICROS);

        String tokenHash = tokenGenerator.hash(
                tokenGenerator.generate()
        );

        RefreshSession session = new RefreshSession(
                UUID.randomUUID(),
                familyId,
                userId,
                tenantId,
                tokenHash,
                now,
                now.plusSeconds(3600),
                now,
                null
        );

        transactionTemplate.executeWithoutResult(status ->
                sessionRepository.save(session)
        );

        Integer affectedRows = transactionTemplate.execute(
                status -> sessionRepository
                        .revokeActiveSessionsByFamilyId(
                                familyId,
                                now.plusSeconds(60)
                        )
        );

        assertEquals(0, affectedRows);

        RefreshSession persisted = sessionRepository
                .findByTokenHash(tokenHash)
                .orElseThrow();

        assertEquals(now, persisted.revokedAt());
    }

    @Test
    void shouldNotAllowTwoSuccessfulRotationsOfSameToken()
            throws Exception {

        UUID tenantId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();

        UUID familyId = createTestFamily(
                tenantId,
                userId
        );

        membershipRepository.save(
                TenantMembership.create(
                        tenantId,
                        userId,
                        TenantRole.TENANT_ADMIN
                )
        );

        Instant now = Instant.now()
                .truncatedTo(ChronoUnit.MICROS);

        String rawToken = tokenGenerator.generate();
        String tokenHash = tokenGenerator.hash(rawToken);

        RefreshSession session = new RefreshSession(
                UUID.randomUUID(),
                familyId,
                userId,
                tenantId,
                tokenHash,
                now,
                now.plusSeconds(3600),
                null,
                null
        );

        transactionTemplate.executeWithoutResult(status ->
                sessionRepository.save(session)
        );

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        Callable<Boolean> task = () -> {

            ready.countDown();

            if (!start.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException(
                        "Timeout aguardando início"
                );
            }

            try {
                RotatedRefreshToken result =
                        rotateRefreshTokenUseCase.rotate(rawToken);

                return result != null;

            } catch (InvalidRefreshSessionException ex) {
                return false;
            }
        };

        try {
            Future<Boolean> first = executor.submit(task);
            Future<Boolean> second = executor.submit(task);

            assertTrue(ready.await(10, TimeUnit.SECONDS));

            start.countDown();

            boolean firstResult =
                    first.get(30, TimeUnit.SECONDS);

            boolean secondResult =
                    second.get(30, TimeUnit.SECONDS);

            long successfulRotations =
                    (firstResult ? 1 : 0)
                            + (secondResult ? 1 : 0);

            assertEquals(
                    1,
                    successfulRotations,
                    "Resultado inesperado: firstResult=" + firstResult
                            + ", secondResult=" + secondResult
            );

            String revocationReason = jdbcTemplate.queryForObject(
                    """
                            SELECT revocation_reason
                            FROM refresh_session_families
                            WHERE id = ?
                            """,
                    String.class,
                    familyId
            );

            assertEquals(
                    "REUSE_DETECTED",
                    revocationReason
            );

            Integer activeSessions = jdbcTemplate.queryForObject(
                    """
                            SELECT COUNT(*)
                            FROM refresh_sessions
                            WHERE family_id = ?
                              AND revoked_at IS NULL
                            """,
                    Integer.class,
                    familyId
            );

            assertNotNull(activeSessions);
            assertEquals(0, activeSessions);

        } finally {
            start.countDown();
            executor.shutdownNow();
        }
    }

    private UUID createTestFamily(
            UUID tenantId,
            UUID userId
    ) {

        Instant now = Instant.now()
                .truncatedTo(ChronoUnit.MICROS);

        jdbcTemplate.update("""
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
                "Spa de Teste",
                "spa-" + tenantId,
                "ACTIVE",
                "America/Sao_Paulo"
        );

        jdbcTemplate.update("""
                        INSERT INTO users (
                            id,
                            email,
                            password_hash,
                            full_name,
                            status,
                            email_verified_at
                        )
                        VALUES (?, ?, ?, ?, ?, ?)
                        """,
                userId,
                "teste-" + userId + "@spaflow.test",
                "hash-ficticio-apenas-para-teste",
                "Usuário de Teste",
                "ACTIVE",
                OffsetDateTime.ofInstant(now, ZoneOffset.UTC)
        );

        UUID familyId = UUID.randomUUID();

        jdbcTemplate.update("""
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
                OffsetDateTime.ofInstant(now, ZoneOffset.UTC)
        );

        return familyId;
    }
}
