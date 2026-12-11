package com.spaflow.identity.integration;

import com.spaflow.shared.support.TestJwtKeys;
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

import java.sql.SQLException;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Testcontainers
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.AFTER_CLASS
)
class RefreshSessionIntegrityIntegrationTest {

    private static final UUID GLOBAL_SCOPE =
            new UUID(0L, 0L);

    @Container
    static final PostgreSQLContainer<?> postgres =
            new PostgreSQLContainer<>("postgres:17")
                    .withDatabaseName(
                            "spaflow_session_integrity"
                    )
                    .withUsername("spaflow_test")
                    .withPassword("spaflow_test");

    @DynamicPropertySource
    static void configureDatabase(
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
    private PlatformTransactionManager transactionManager;

    private TransactionTemplate transactions;

    private UUID userA;
    private UUID userB;
    private UUID tenantA;
    private UUID tenantB;

    @BeforeEach
    void setUp() {

        transactions =
                new TransactionTemplate(transactionManager);

        userA = UUID.randomUUID();
        userB = UUID.randomUUID();

        tenantA = UUID.randomUUID();
        tenantB = UUID.randomUUID();

        createTenant(tenantA);
        createTenant(tenantB);

        createUser(userA);
        createUser(userB);
    }

    // DB01 - Migration original.

    @Test
    void shouldHaveMigrationV037Installed() {

        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*)
                FROM flyway_schema_history
                WHERE version = '037'
                  AND success = true
                """, Integer.class);

        assertEquals(1, count);
    }

    // DB02 - Escopo tenant válido.

    @Test
    void shouldAcceptMatchingTenantSession() {

        UUID family = createFamily(userA, tenantA);

        UUID session = createSession(
                family,
                userA,
                tenantA
        );

        assertEquals(
                tenantA,
                findSessionScope(session)
        );
    }

    // DB03 - Escopo global válido.

    @Test
    void shouldAcceptMatchingGlobalSession() {

        UUID family = createFamily(userA, null);

        UUID session = createSession(
                family,
                userA,
                null
        );

        assertEquals(
                GLOBAL_SCOPE,
                findSessionScope(session)
        );
    }

    // DB04 - Usuário divergente.

    @Test
    void shouldRejectDifferentUser() {

        UUID family = createFamily(userA, tenantA);

        assertViolation(
                "23503",
                "fk_refresh_session_family_identity",
                () -> createSession(
                        family,
                        userB,
                        tenantA
                )
        );
    }

    // DB05 - Tenant divergente.

    @Test
    void shouldRejectDifferentTenant() {

        UUID family = createFamily(userA, tenantA);

        assertViolation(
                "23503",
                "fk_refresh_session_family_identity",
                () -> createSession(
                        family,
                        userA,
                        tenantB
                )
        );
    }

    // DB06 - Sessão global em família tenant.

    @Test
    void shouldRejectGlobalSessionInTenantFamily() {

        UUID family = createFamily(userA, tenantA);

        assertViolation(
                "23503",
                "fk_refresh_session_family_identity",
                () -> createSession(
                        family,
                        userA,
                        null
                )
        );
    }

    // DB07 - Sessão tenant em família global.

    @Test
    void shouldRejectTenantSessionInGlobalFamily() {

        UUID family = createFamily(userA, null);

        assertViolation(
                "23503",
                "fk_refresh_session_family_identity",
                () -> createSession(
                        family,
                        userA,
                        tenantA
                )
        );
    }

    // DB08 - Usuário divergente em escopo global.

    @Test
    void shouldRejectDifferentUserInGlobalScope() {

        UUID family = createFamily(userA, null);

        assertViolation(
                "23503",
                "fk_refresh_session_family_identity",
                () -> createSession(
                        family,
                        userB,
                        null
                )
        );
    }

    // DB09 - Sucessor válido.

    @Test
    void shouldAcceptSuccessorInSameFamily() {

        UUID family = createFamily(userA, tenantA);

        UUID previous = createSession(
                family,
                userA,
                tenantA
        );

        UUID successor = createSession(
                family,
                userA,
                tenantA
        );

        transactions.executeWithoutResult(status ->
                replaceSession(previous, successor)
        );

        UUID persistedSuccessor = jdbc.queryForObject("""
                SELECT replaced_by_session_id
                FROM refresh_sessions
                WHERE id = ?
                """, UUID.class, previous);

        assertEquals(
                successor,
                persistedSuccessor
        );
    }

    // DB10 - Sucessor de outra família.

    @Test
    void shouldRejectSuccessorFromAnotherFamily() {

        UUID familyA = createFamily(userA, tenantA);
        UUID familyB = createFamily(userA, tenantA);

        UUID previous = createSession(
                familyA,
                userA,
                tenantA
        );

        UUID successor = createSession(
                familyB,
                userA,
                tenantA
        );

        assertViolation(
                "23503",
                "fk_refresh_session_successor_identity",
                () -> replaceSession(previous, successor)
        );

        assertSessionNotReplaced(previous);
    }

    // DB11 - Autorreferência.

    @Test
    void shouldRejectSelfReplacement() {

        UUID family = createFamily(userA, tenantA);

        UUID session = createSession(
                family,
                userA,
                tenantA
        );

        assertViolation(
                "23514",
                "ck_refresh_session_not_self_replaced",
                () -> replaceSession(session, session)
        );

        assertSessionNotReplaced(session);
    }

    // DB12 - Substituição sem revogação.

    @Test
    void shouldRejectReplacementWithoutRevocation() {

        UUID family = createFamily(userA, tenantA);

        UUID previous = createSession(
                family,
                userA,
                tenantA
        );

        UUID successor = createSession(
                family,
                userA,
                tenantA
        );

        assertViolation(
                "23514",
                "ck_refresh_session_replaced_revoked",
                () -> jdbc.update("""
                                UPDATE refresh_sessions
                                SET replaced_by_session_id = ?
                                WHERE id = ?
                                """,
                        successor,
                        previous
                )
        );

        assertSessionNotReplaced(previous);
    }

    // DB13 - Sucessor compartilhado.

    @Test
    void shouldRejectSharedSuccessor() {

        UUID family = createFamily(userA, tenantA);

        UUID previousA = createSession(
                family,
                userA,
                tenantA
        );

        UUID previousB = createSession(
                family,
                userA,
                tenantA
        );

        UUID successor = createSession(
                family,
                userA,
                tenantA
        );

        transactions.executeWithoutResult(status ->
                replaceSession(previousA, successor)
        );

        assertViolation(
                "23505",
                "uq_refresh_session_successor",
                () -> replaceSession(previousB, successor)
        );

        assertSessionNotReplaced(previousB);
    }

    // DB14 - Hash inválido.

    @Test
    void shouldRejectNonHexadecimalHash() {

        UUID family = createFamily(userA, tenantA);

        assertViolation(
                "23514",
                "ck_refresh_session_hash_format",
                () -> insertSession(
                        family,
                        userA,
                        tenantA,
                        "z".repeat(64)
                )
        );
    }

    // DB15 - Hash curto.

    @Test
    void shouldRejectShortHash() {

        UUID family = createFamily(userA, tenantA);

        assertViolation(
                "23514",
                "ck_refresh_session_hash_format",
                () -> insertSession(
                        family,
                        userA,
                        tenantA,
                        "a".repeat(63)
                )
        );
    }

    // DB16 - Revogação anterior à criação.

    @Test
    void shouldRejectRevocationBeforeCreation() {

        UUID family = createFamily(userA, tenantA);

        UUID session = createSession(
                family,
                userA,
                tenantA
        );

        assertViolation(
                "23514",
                "ck_refresh_session_revocation_time",
                () -> jdbc.update("""
                        UPDATE refresh_sessions
                        SET revoked_at =
                            created_at - INTERVAL '1 second'
                        WHERE id = ?
                        """, session)
        );
    }

    // DB17 - UUID reservado.

    @Test
    void shouldRejectReservedTenantIdentifier() {

        assertViolation(
                "23514",
                "ck_tenants_reserved_scope_id",
                () -> createTenant(GLOBAL_SCOPE)
        );
    }

    // DB18 - Migration dos contextos.

    @Test
    void shouldHaveMigrationV060Installed() {

        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*)
                FROM flyway_schema_history
                WHERE version = '060'
                  AND success = true
                """, Integer.class);

        assertEquals(1, count);
    }

    // DB19 - Sessão CUSTOMER global válida.

    @Test
    void shouldAcceptMatchingCustomerSession() {

        UUID family = createFamily(
                userA,
                null,
                "CUSTOMER"
        );

        UUID session = createSession(
                family,
                userA,
                null
        );

        assertEquals(
                "CUSTOMER",
                findFamilyContext(family)
        );

        assertEquals(
                GLOBAL_SCOPE,
                findSessionScope(session)
        );
    }

    // DB20 - Contexto TENANT exige tenant.

    @Test
    void shouldRejectTenantContextWithoutTenant() {

        assertViolation(
                "23514",
                "ck_refresh_family_context_tenant",
                () -> createFamily(
                        userA,
                        null,
                        "TENANT"
                )
        );
    }

    // DB21 - Contexto PLATFORM não aceita tenant.

    @Test
    void shouldRejectPlatformContextWithTenant() {

        assertViolation(
                "23514",
                "ck_refresh_family_context_tenant",
                () -> createFamily(
                        userA,
                        tenantA,
                        "PLATFORM"
                )
        );
    }

    // DB22 - Contexto CUSTOMER não aceita tenant.

    @Test
    void shouldRejectCustomerContextWithTenant() {

        assertViolation(
                "23514",
                "ck_refresh_family_context_tenant",
                () -> createFamily(
                        userA,
                        tenantA,
                        "CUSTOMER"
                )
        );
    }

    // DB23 - Isolamento entre famílias globais.

    @Test
    void shouldRejectCustomerSuccessorInPlatformFamily() {

        UUID platformFamily = createFamily(
                userA,
                null,
                "PLATFORM"
        );

        UUID customerFamily = createFamily(
                userA,
                null,
                "CUSTOMER"
        );

        UUID platformSession = createSession(
                platformFamily,
                userA,
                null
        );

        UUID customerSession = createSession(
                customerFamily,
                userA,
                null
        );

        assertViolation(
                "23503",
                "fk_refresh_session_successor_identity",
                () -> replaceSession(
                        platformSession,
                        customerSession
                )
        );

        assertSessionNotReplaced(platformSession);
    }

    // Fixtures.

    private void createTenant(UUID id) {

        jdbc.update("""
                        INSERT INTO tenants (
                            id,
                            name,
                            slug,
                            status,
                            timezone
                        )
                        VALUES (
                            ?, ?, ?,
                            'ACTIVE',
                            'America/Sao_Paulo'
                        )
                        """,
                id,
                "Integrity Test",
                "integrity-" + id
        );
    }

    private void createUser(UUID id) {

        jdbc.update("""
                        INSERT INTO users (
                            id,
                            email,
                            password_hash,
                            full_name,
                            status
                        )
                        VALUES (?, ?, ?, ?, 'ACTIVE')
                        """,
                id,
                id + "@example.test",
                "test-only-password-hash",
                "Integrity Test User"
        );
    }

    private UUID createFamily(
            UUID userId,
            UUID tenantId
    ) {

        String context = tenantId == null
                ? "PLATFORM"
                : "TENANT";

        return createFamily(
                userId,
                tenantId,
                context
        );
    }

    private UUID createFamily(
            UUID userId,
            UUID tenantId,
            String context
    ) {

        UUID id = UUID.randomUUID();

        jdbc.update("""
                        INSERT INTO refresh_session_families (
                            id,
                            user_id,
                            tenant_id,
                            authentication_context
                        )
                        VALUES (?, ?, ?, ?)
                        """,
                id,
                userId,
                tenantId,
                context
        );

        return id;
    }

    private UUID createSession(
            UUID familyId,
            UUID userId,
            UUID tenantId
    ) {

        return insertSession(
                familyId,
                userId,
                tenantId,
                randomHash()
        );
    }

    private UUID insertSession(
            UUID familyId,
            UUID userId,
            UUID tenantId,
            String tokenHash
    ) {

        UUID id = UUID.randomUUID();

        jdbc.update("""
                        INSERT INTO refresh_sessions (
                            id,
                            family_id,
                            user_id,
                            tenant_id,
                            token_hash,
                            created_at,
                            expires_at
                        )
                        VALUES (
                            ?, ?, ?, ?, ?,
                            CURRENT_TIMESTAMP,
                            CURRENT_TIMESTAMP + INTERVAL '1 hour'
                        )
                        """,
                id,
                familyId,
                userId,
                tenantId,
                tokenHash
        );

        return id;
    }

    private UUID findSessionScope(UUID sessionId) {

        return jdbc.queryForObject("""
                SELECT tenant_scope_id
                FROM refresh_sessions
                WHERE id = ?
                """, UUID.class, sessionId);
    }

    private String findFamilyContext(UUID familyId) {

        return jdbc.queryForObject("""
                SELECT authentication_context
                FROM refresh_session_families
                WHERE id = ?
                """, String.class, familyId);
    }

    private String randomHash() {

        return (
                UUID.randomUUID().toString()
                        + UUID.randomUUID()
        ).replace("-", "");
    }

    private void replaceSession(
            UUID previous,
            UUID successor
    ) {

        int updated = jdbc.update("""
                        UPDATE refresh_sessions
                        SET revoked_at = CURRENT_TIMESTAMP,
                            replaced_by_session_id = ?
                        WHERE id = ?
                        """,
                successor,
                previous
        );

        assertEquals(1, updated);
    }

    private void assertSessionNotReplaced(UUID id) {

        Boolean unchanged = jdbc.queryForObject("""
                SELECT revoked_at IS NULL
                   AND replaced_by_session_id IS NULL
                FROM refresh_sessions
                WHERE id = ?
                """, Boolean.class, id);

        assertEquals(
                Boolean.TRUE,
                unchanged
        );
    }

    private void assertViolation(
            String expectedSqlState,
            String expectedConstraint,
            Runnable operation
    ) {

        RuntimeException exception = assertThrows(
                RuntimeException.class,
                () -> transactions.executeWithoutResult(
                        status -> operation.run()
                )
        );

        Throwable current = exception;

        SQLException sqlException = null;

        while (current != null) {

            if (current instanceof SQLException candidate) {

                if (expectedSqlState.equals(
                        candidate.getSQLState()
                )) {

                    sqlException = candidate;
                    break;
                }
            }

            current = current.getCause();
        }

        assertNotNull(
                sqlException,
                "SQLSTATE esperado: " + expectedSqlState
        );

        assertTrue(
                sqlException.getMessage() != null
                        && sqlException.getMessage()
                        .contains(expectedConstraint),
                "Constraint esperada: " + expectedConstraint
        );
    }
}
