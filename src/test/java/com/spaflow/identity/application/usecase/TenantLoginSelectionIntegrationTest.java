package com.spaflow.identity.application.usecase;

import com.spaflow.identity.application.exception.InvalidCredentialsException;
import com.spaflow.identity.application.port.in.IssuedLoginSession;
import com.spaflow.identity.application.port.in.SecurityRequestContext;
import com.spaflow.identity.application.port.in.TenantLoginResult;
import com.spaflow.identity.application.port.in.TenantLoginUseCase;
import com.spaflow.identity.application.port.out.PasswordHasherPort;
import com.spaflow.shared.config.ProductionIntegrationProperties;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.MOCK
)
@ActiveProfiles(
        profiles = "prod",
        inheritProfiles = false
)
@Testcontainers
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.AFTER_CLASS
)
class TenantLoginSelectionIntegrationTest {

    private static final String PASSWORD =
            "Integration-Test-Password-2026!";

    private static final SecurityRequestContext CONTEXT =
            new SecurityRequestContext(
                    "192.0.2.50",
                    "SpaFlow-Tenant-Integration-Test"
            );

    @Container
    static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:17")
                    .withDatabaseName(
                            "spaflow_tenant_selection"
                    )
                    .withUsername("spaflow_test")
                    .withPassword(
                            UUID.randomUUID().toString()
                    );

    @DynamicPropertySource
    static void configureProperties(
            DynamicPropertyRegistry registry
    ) {

        ProductionIntegrationProperties.register(
                registry,
                POSTGRES
        );
    }

    @Autowired
    private TenantLoginUseCase loginUseCase;

    @Autowired
    private PasswordHasherPort passwordHasher;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private JwtDecoder jwtDecoder;

    @Autowired
    private Flyway flyway;

    private UUID userId;

    private UUID tenantA;

    private UUID tenantB;

    private UUID tenantC;

    private String email;

    @BeforeEach
    void setUp() {

        userId = UUID.randomUUID();

        tenantA = UUID.randomUUID();

        tenantB = UUID.randomUUID();

        tenantC = UUID.randomUUID();

        email = "tenant-" + userId + "@spaflow.test";

        createTenant(tenantA, "Spa A");

        createTenant(tenantB, "Spa B");

        createTenant(tenantC, "Spa C");

        jdbc.update(
                """
                        INSERT INTO users (
                            id,
                            email,
                            password_hash,
                            full_name,
                            status,
                            email_verified_at
                        )
                        VALUES (?, ?, ?, ?, 'ACTIVE', now())
                        """,
                userId,
                email,
                passwordHasher.hash(PASSWORD),
                "Administrador de Teste"
        );
    }

    @Test
    void shouldApplyMigrationV061() {

        assertDoesNotThrow(flyway::validate);

        assertEquals(
                0,
                flyway.info().pending().length
        );

        assertEquals(
                1,
                count(
                        """
                                SELECT COUNT(*)::integer
                                FROM flyway_schema_history
                                WHERE version = '061'
                                  AND success = true
                                """
                )
        );
    }

    @Test
    void shouldRejectUserWithoutTenantMembership() {

        assertThrows(
                InvalidCredentialsException.class,
                this::login
        );

        assertEquals(0, familyCount());

        assertEquals(0, selectionCount());
    }

    @Test
    void shouldAuthenticateUserWithSingleTenant() {

        createMembership(
                tenantA,
                "TENANT_OWNER"
        );

        var result = assertInstanceOf(
                TenantLoginResult.Authenticated.class,
                login()
        );

        assertSession(
                result.session(),
                tenantA,
                "TENANT_OWNER"
        );

        assertEquals(1, familyCount());

        assertEquals(0, selectionCount());
    }

    @Test
    void shouldRequireSelectionForMultipleTenants() {

        createMultipleMemberships();

        var result = selection();

        assertEquals(
                2,
                result.tenants().size()
        );

        assertEquals(
                List.of(tenantA, tenantB),
                result.tenants()
                        .stream()
                        .map(option -> option.tenantId())
                        .toList()
        );

        assertEquals(0, familyCount());

        assertEquals(1, selectionCount());

        assertEquals(
                0,
                count(
                        """
                                SELECT COUNT(*)::integer
                                FROM tenant_login_selections
                                WHERE token_hash = ?
                                """,
                        result.selectionToken()
                )
        );

        assertEquals(
                2,
                count(
                        """
                                SELECT COUNT(*)::integer
                                FROM tenant_login_selection_options o
                                JOIN tenant_login_selections s
                                  ON s.id = o.selection_id
                                WHERE s.user_id = ?
                                """,
                        userId
                )
        );
    }

    @Test
    void shouldAuthenticateSelectedTenant() {

        createMultipleMemberships();

        var result = selection();

        IssuedLoginSession session =
                select(
                        result.selectionToken(),
                        tenantB
                );

        assertSession(
                session,
                tenantB,
                "TENANT_ADMIN"
        );

        assertEquals(1, familyCount());

        assertEquals(1, consumedSelectionCount());
    }

    @Test
    void shouldRejectTenantOutsideOriginalOptions() {

        createMultipleMemberships();

        var result = selection();

        assertThrows(
                InvalidCredentialsException.class,
                () -> select(
                        result.selectionToken(),
                        tenantC
                )
        );

        assertEquals(0, familyCount());

        assertEquals(0, consumedSelectionCount());

        assertSession(
                select(
                        result.selectionToken(),
                        tenantA
                ),
                tenantA,
                "TENANT_OWNER"
        );
    }

    @Test
    void shouldRejectMembershipCreatedAfterSelection() {

        createMultipleMemberships();

        var result = selection();

        createMembership(
                tenantC,
                "TENANT_OWNER"
        );

        assertThrows(
                InvalidCredentialsException.class,
                () -> select(
                        result.selectionToken(),
                        tenantC
                )
        );

        assertEquals(0, familyCount());

        assertEquals(0, consumedSelectionCount());
    }

    @Test
    void shouldRejectSelectionTokenReuse() {

        createMultipleMemberships();

        var result = selection();

        select(
                result.selectionToken(),
                tenantA
        );

        assertThrows(
                InvalidCredentialsException.class,
                () -> select(
                        result.selectionToken(),
                        tenantB
                )
        );

        assertEquals(1, familyCount());

        assertEquals(1, consumedSelectionCount());
    }

    @Test
    void shouldRejectExpiredSelection() {

        createMultipleMemberships();

        var result = selection();

        jdbc.update(
                """
                        UPDATE tenant_login_selections
                        SET created_at = now() - interval '10 minutes',
                            expires_at = now() - interval '5 minutes'
                        WHERE user_id = ?
                        """,
                userId
        );

        assertThrows(
                InvalidCredentialsException.class,
                () -> select(
                        result.selectionToken(),
                        tenantA
                )
        );

        assertEquals(0, familyCount());

        assertEquals(0, consumedSelectionCount());
    }

    @Test
    void shouldRejectSelectionAfterMembershipSuspension() {

        createMultipleMemberships();

        var result = selection();

        jdbc.update(
                """
                        UPDATE tenant_memberships
                        SET status = 'SUSPENDED'
                        WHERE user_id = ?
                          AND tenant_id = ?
                        """,
                userId,
                tenantA
        );

        assertThrows(
                InvalidCredentialsException.class,
                () -> select(
                        result.selectionToken(),
                        tenantA
                )
        );

        assertEquals(0, familyCount());

        assertSession(
                select(
                        result.selectionToken(),
                        tenantB
                ),
                tenantB,
                "TENANT_ADMIN"
        );
    }

    @Test
    void shouldRejectSelectionAfterTenantSuspension() {

        createMultipleMemberships();

        var result = selection();

        jdbc.update(
                """
                        UPDATE tenants
                        SET status = 'SUSPENDED'
                        WHERE id = ?
                        """,
                tenantA
        );

        assertThrows(
                InvalidCredentialsException.class,
                () -> select(
                        result.selectionToken(),
                        tenantA
                )
        );

        assertEquals(0, familyCount());
    }

    @Test
    void shouldRejectSelectionAfterUserBlocked() {

        createMultipleMemberships();

        var result = selection();

        jdbc.update(
                """
                        UPDATE users
                        SET status = 'BLOCKED'
                        WHERE id = ?
                        """,
                userId
        );

        assertThrows(
                InvalidCredentialsException.class,
                () -> select(
                        result.selectionToken(),
                        tenantA
                )
        );

        assertEquals(0, familyCount());

        assertEquals(0, consumedSelectionCount());
    }

    @Test
    void shouldRejectSelectionAfterUserDisabled() {

        createMultipleMemberships();

        var result = selection();

        jdbc.update(
                """
                        UPDATE users
                        SET status = 'DISABLED'
                        WHERE id = ?
                        """,
                userId
        );

        assertThrows(
                InvalidCredentialsException.class,
                () -> select(
                        result.selectionToken(),
                        tenantA
                )
        );

        assertEquals(0, familyCount());

        assertEquals(0, consumedSelectionCount());
    }

    @Test
    void shouldRejectSelectionAfterPasswordChange() {

        createMultipleMemberships();

        var result = selection();

        jdbc.update(
                """
                        UPDATE users
                        SET password_hash = ?
                        WHERE id = ?
                        """,
                passwordHasher.hash(
                        "Another-Password-2026!"
                ),
                userId
        );

        assertThrows(
                InvalidCredentialsException.class,
                () -> select(
                        result.selectionToken(),
                        tenantA
                )
        );

        assertEquals(0, familyCount());

        assertEquals(0, consumedSelectionCount());
    }

    @Test
    void shouldRejectSelectionAfterEmailVerificationRemoval() {

        createMultipleMemberships();

        var result = selection();

        jdbc.update(
                """
                        UPDATE users
                        SET email_verified_at = NULL
                        WHERE id = ?
                        """,
                userId
        );

        assertThrows(
                InvalidCredentialsException.class,
                () -> select(
                        result.selectionToken(),
                        tenantA
                )
        );

        assertEquals(0, familyCount());
    }

    @Test
    void shouldUseCurrentMembershipRoleDuringSelection() {

        createMultipleMemberships();

        var result = selection();

        jdbc.update(
                """
                        UPDATE tenant_memberships
                        SET role = 'TENANT_STAFF'
                        WHERE user_id = ?
                          AND tenant_id = ?
                        """,
                userId,
                tenantB
        );

        assertSession(
                select(
                        result.selectionToken(),
                        tenantB
                ),
                tenantB,
                "TENANT_STAFF"
        );
    }

    @Test
    void shouldPreserveLegacyLoginWithExplicitTenant() {

        createMultipleMemberships();

        var result = assertInstanceOf(
                TenantLoginResult.Authenticated.class,
                loginUseCase.login(
                        email,
                        PASSWORD,
                        tenantB,
                        CONTEXT
                )
        );

        assertSession(
                result.session(),
                tenantB,
                "TENANT_ADMIN"
        );

        assertEquals(0, selectionCount());

        assertEquals(1, familyCount());
    }

    @Test
    void shouldRejectUnauthorizedExplicitTenant() {

        createMultipleMemberships();

        assertThrows(
                InvalidCredentialsException.class,
                () -> loginUseCase.login(
                        email,
                        PASSWORD,
                        tenantC,
                        CONTEXT
                )
        );

        assertEquals(0, familyCount());

        assertEquals(0, selectionCount());
    }

    @Test
    void shouldExcludeSuspendedMembershipFromEligibleTenants() {

        createMultipleMemberships();

        jdbc.update(
                """
                        UPDATE tenant_memberships
                        SET status = 'SUSPENDED'
                        WHERE user_id = ?
                          AND tenant_id = ?
                        """,
                userId,
                tenantB
        );

        var result = assertInstanceOf(
                TenantLoginResult.Authenticated.class,
                login()
        );

        assertSession(
                result.session(),
                tenantA,
                "TENANT_OWNER"
        );
    }

    @Test
    void shouldExcludeSuspendedTenantFromEligibleTenants() {

        createMultipleMemberships();

        jdbc.update(
                """
                        UPDATE tenants
                        SET status = 'SUSPENDED'
                        WHERE id = ?
                        """,
                tenantB
        );

        var result = assertInstanceOf(
                TenantLoginResult.Authenticated.class,
                login()
        );

        assertSession(
                result.session(),
                tenantA,
                "TENANT_OWNER"
        );
    }

    @Test
    void shouldRejectInvalidPasswordWithoutCreatingSelection() {

        createMultipleMemberships();

        assertThrows(
                InvalidCredentialsException.class,
                () -> loginUseCase.login(
                        email,
                        "incorrect-password",
                        null,
                        CONTEXT
                )
        );

        assertEquals(0, selectionCount());

        assertEquals(0, familyCount());
    }

    @Test
    void shouldRejectUnknownSelectionToken() {

        createMultipleMemberships();

        assertThrows(
                InvalidCredentialsException.class,
                () -> select(
                        "Z".repeat(43),
                        tenantA
                )
        );

        assertEquals(0, familyCount());
    }

    @Test
    void shouldAllowOnlyOneConcurrentSelection()
            throws Exception {

        createMultipleMemberships();

        var result = selection();

        CountDownLatch ready =
                new CountDownLatch(2);

        CountDownLatch start =
                new CountDownLatch(1);

        try (var executor =
                     Executors.newFixedThreadPool(2)) {

            var first = executor.submit(
                    concurrentSelection(
                            result.selectionToken(),
                            tenantA,
                            ready,
                            start
                    )
            );

            var second = executor.submit(
                    concurrentSelection(
                            result.selectionToken(),
                            tenantB,
                            ready,
                            start
                    )
            );

            try {

                assertTrue(
                        ready.await(
                                10,
                                TimeUnit.SECONDS
                        )
                );

            } finally {

                start.countDown();
            }

            boolean firstSucceeded =
                    first.get(
                            30,
                            TimeUnit.SECONDS
                    );

            boolean secondSucceeded =
                    second.get(
                            30,
                            TimeUnit.SECONDS
                    );

            assertNotEquals(
                    firstSucceeded,
                    secondSucceeded,
                    "Somente uma seleção deve ser concluída."
            );
        }

        assertEquals(1, familyCount());

        assertEquals(1, consumedSelectionCount());

        assertEquals(
                1,
                count(
                        """
                                SELECT COUNT(*)::integer
                                FROM refresh_sessions s
                                JOIN refresh_session_families f
                                  ON f.id = s.family_id
                                WHERE f.user_id = ?
                                """,
                        userId
                )
        );
    }

    private Callable<Boolean> concurrentSelection(
            String token,
            UUID tenantId,
            CountDownLatch ready,
            CountDownLatch start
    ) {

        return () -> {

            ready.countDown();

            if (!start.await(
                    10,
                    TimeUnit.SECONDS
            )) {

                throw new IllegalStateException(
                        "Timeout ao iniciar seleção concorrente."
                );
            }

            try {

                select(token, tenantId);

                return true;

            } catch (InvalidCredentialsException exception) {

                return false;
            }
        };
    }

    private TenantLoginResult login() {

        return loginUseCase.login(
                email,
                PASSWORD,
                null,
                CONTEXT
        );
    }

    private TenantLoginResult.SelectionRequired selection() {

        return assertInstanceOf(
                TenantLoginResult.SelectionRequired.class,
                login()
        );
    }

    private IssuedLoginSession select(
            String token,
            UUID tenantId
    ) {

        return loginUseCase.selectTenant(
                token,
                tenantId,
                CONTEXT
        );
    }

    private void assertSession(
            IssuedLoginSession session,
            UUID expectedTenant,
            String expectedRole
    ) {

        assertNotNull(session);

        assertNotNull(session.refreshToken());

        Jwt jwt = jwtDecoder.decode(
                session.accessToken()
        );

        assertEquals(
                userId.toString(),
                jwt.getSubject()
        );

        assertEquals(
                "TENANT",
                jwt.getClaimAsString("context")
        );

        assertEquals(
                expectedTenant.toString(),
                jwt.getClaimAsString("tenant_id")
        );

        assertEquals(
                expectedRole,
                jwt.getClaimAsString("role")
        );

        assertEquals(
                expectedTenant,
                session.identity().tenantId()
        );
    }

    private void createTenant(
            UUID tenantId,
            String name
    ) {

        jdbc.update(
                """
                        INSERT INTO tenants (
                            id,
                            name,
                            slug,
                            status,
                            timezone
                        )
                        VALUES (
                            ?, ?, ?, 'ACTIVE', 'America/Sao_Paulo'
                        )
                        """,
                tenantId,
                name,
                "selection-" + tenantId
        );
    }

    private void createMembership(
            UUID tenantId,
            String role
    ) {

        jdbc.update(
                """
                        INSERT INTO tenant_memberships (
                            tenant_id,
                            user_id,
                            role,
                            status
                        )
                        VALUES (?, ?, ?, 'ACTIVE')
                        """,
                tenantId,
                userId,
                role
        );
    }

    private void createMultipleMemberships() {

        createMembership(
                tenantA,
                "TENANT_OWNER"
        );

        createMembership(
                tenantB,
                "TENANT_ADMIN"
        );
    }

    private int familyCount() {

        return count(
                """
                        SELECT COUNT(*)::integer
                        FROM refresh_session_families
                        WHERE user_id = ?
                          AND authentication_context = 'TENANT'
                        """,
                userId
        );
    }

    private int selectionCount() {

        return count(
                """
                        SELECT COUNT(*)::integer
                        FROM tenant_login_selections
                        WHERE user_id = ?
                        """,
                userId
        );
    }

    private int consumedSelectionCount() {

        return count(
                """
                        SELECT COUNT(*)::integer
                        FROM tenant_login_selections
                        WHERE user_id = ?
                          AND consumed_at IS NOT NULL
                        """,
                userId
        );
    }

    private int count(
            String sql,
            Object... arguments
    ) {

        Integer result = jdbc.queryForObject(
                sql,
                Integer.class,
                arguments
        );

        return result == null ? 0 : result;
    }
}
