package com.spaflow.access.support;

import com.spaflow.access.application.port.in.SupportGrantUseCase;
import com.spaflow.access.domain.model.SupportGrant;
import com.spaflow.shared.security.PermissionAuthorizationService;
import com.spaflow.shared.support.TestJwtKeys;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

@SpringBootTest
@Testcontainers
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.AFTER_CLASS
)
public abstract class SupportGrantIntegrationTestSupport {

    protected static final String BOOKING_READ =
            "tenant.bookings.read";

    protected static final String SERVICE_READ =
            "tenant.services.read";

    protected static final String PROFESSIONAL_READ =
            "tenant.professionals.read";

    protected static final String AVAILABILITY_READ =
            "tenant.availability.read";

    protected static final String SETTINGS_READ =
            "tenant.settings.read";

    protected static final String SUPPORT_GRANT_CREATED =
            "SUPPORT_GRANT_CREATED";

    protected static final String SUPPORT_GRANT_REVOKED =
            "SUPPORT_GRANT_REVOKED";

    protected static final List<String> DEFAULT_PERMISSIONS =
            List.of(BOOKING_READ);

    @Container
    protected static final PostgreSQLContainer<?> postgres =
            new PostgreSQLContainer<>("postgres:17")
                    .withDatabaseName(
                            "spaflow_support_integration"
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
    protected JdbcTemplate jdbc;

    @Autowired
    protected SupportGrantUseCase supportGrants;

    @Autowired
    protected PermissionAuthorizationService authorization;

    @Autowired
    protected PlatformTransactionManager transactionManager;

    protected UUID ownerId;

    protected UUID beneficiaryId;

    protected UUID otherBeneficiaryId;

    protected UUID tenantA;

    protected UUID tenantB;

    @BeforeEach
    protected void prepareSupportFixtures() {

        TransactionTemplate transaction =
                new TransactionTemplate(transactionManager);

        transaction.executeWithoutResult(status -> {

            ownerId = createUser();

            beneficiaryId = createUser();

            otherBeneficiaryId = createUser();

            tenantA = createTenant();

            tenantB = createTenant();

            createPlatformMembership(
                    ownerId,
                    "PLATFORM_OWNER"
            );

            createPlatformMembership(
                    beneficiaryId,
                    "PLATFORM_ADMIN"
            );

            createPlatformMembership(
                    otherBeneficiaryId,
                    "PLATFORM_ADMIN"
            );
        });
    }

    // ========================================================
    // AUTENTICACAO
    // ========================================================

    protected JwtAuthenticationToken ownerAuthentication() {

        return platformAuthentication(
                ownerId,
                "PLATFORM_OWNER"
        );
    }

    protected JwtAuthenticationToken beneficiaryAuthentication() {

        return platformAuthentication(
                beneficiaryId,
                "PLATFORM_ADMIN"
        );
    }

    protected JwtAuthenticationToken platformAuthentication(
            UUID userId,
            String role
    ) {

        Instant now = Instant.now();

        Jwt jwt = Jwt.withTokenValue(
                        "support-integration-test-token"
                )
                .header("alg", "RS256")
                .subject(userId.toString())
                .issuedAt(now.minusSeconds(10))
                .expiresAt(now.plusSeconds(3600))
                .claim("context", "PLATFORM")
                .claim("role", role)
                .build();

        return new JwtAuthenticationToken(
                jwt,
                List.of()
        );
    }

    // ========================================================
    // COMANDOS E CONCESSOES
    // ========================================================

    protected SupportGrantUseCase.GrantCommand command(
            UUID userId,
            UUID tenantId
    ) {

        return command(
                userId,
                tenantId,
                DEFAULT_PERMISSIONS
        );
    }

    protected SupportGrantUseCase.GrantCommand command(
            UUID userId,
            UUID tenantId,
            List<String> permissionCodes
    ) {

        return new SupportGrantUseCase.GrantCommand(
                userId,
                tenantId,
                "Suporte operacional autorizado",
                Instant.now().plusSeconds(3600),
                permissionCodes
        );
    }

    protected SupportGrant createGrant(
            UUID userId,
            UUID tenantId
    ) {

        return createGrant(
                userId,
                tenantId,
                DEFAULT_PERMISSIONS
        );
    }

    protected SupportGrant createGrant(
            UUID userId,
            UUID tenantId,
            List<String> permissionCodes
    ) {

        return supportGrants.create(
                ownerAuthentication(),
                command(
                        userId,
                        tenantId,
                        permissionCodes
                )
        );
    }

    protected long countGrants(
            UUID userId,
            UUID tenantId
    ) {

        Long result = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM access_support_grants
                        WHERE user_id = ?
                          AND tenant_id = ?
                        """,
                Long.class,
                userId,
                tenantId
        );

        assertNotNull(result);

        return result;
    }

    protected long countActiveGrants(
            UUID userId,
            UUID tenantId
    ) {

        Long result = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM access_support_grants
                        WHERE user_id = ?
                          AND tenant_id = ?
                          AND revoked_at IS NULL
                          AND expires_at > now()
                        """,
                Long.class,
                userId,
                tenantId
        );

        assertNotNull(result);

        return result;
    }

    // ========================================================
    // PERMISSOES DA CONCESSAO
    // ========================================================

    protected long countGrantPermissions(
            UUID grantId
    ) {

        Long result = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM access_support_grant_permissions
                        WHERE grant_id = ?
                        """,
                Long.class,
                grantId
        );

        assertNotNull(result);

        return result;
    }

    protected List<String> findGrantPermissions(
            UUID grantId
    ) {

        return jdbc.queryForList(
                """
                        SELECT permission_code
                        FROM access_support_grant_permissions
                        WHERE grant_id = ?
                        ORDER BY permission_code
                        """,
                String.class,
                grantId
        );
    }

    protected boolean hasGrantPermission(
            UUID grantId,
            String permissionCode
    ) {

        Boolean result = jdbc.queryForObject(
                """
                        SELECT EXISTS (
                            SELECT 1
                            FROM access_support_grant_permissions
                            WHERE grant_id = ?
                              AND permission_code = ?
                        )
                        """,
                Boolean.class,
                grantId,
                permissionCode
        );

        return Boolean.TRUE.equals(result);
    }

    // ========================================================
    // AUDITORIA
    // ========================================================

    protected long countAudit(
            UUID userId,
            UUID tenantId,
            String action
    ) {

        Long result = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM access_audit_events
                        WHERE actor_user_id = ?
                          AND target_user_id = ?
                          AND tenant_id = ?
                          AND action = ?
                        """,
                Long.class,
                ownerId,
                userId,
                tenantId,
                action
        );

        assertNotNull(result);

        return result;
    }

    // ========================================================
    // OVERRIDES
    // ========================================================

    protected void setOverride(
            UUID userId,
            UUID tenantId,
            String permission,
            String effect
    ) {

        TransactionTemplate transaction =
                new TransactionTemplate(transactionManager);

        transaction.executeWithoutResult(status -> {

            jdbc.update(
                    """
                            DELETE FROM access_user_overrides
                            WHERE user_id = ?
                              AND tenant_id = ?
                              AND permission_code = ?
                            """,
                    userId,
                    tenantId,
                    permission
            );

            assertEquals(
                    1,
                    jdbc.update(
                            """
                                    INSERT INTO access_user_overrides (
                                        id,
                                        user_id,
                                        tenant_id,
                                        permission_code,
                                        effect,
                                        granted_by
                                    )
                                    VALUES (?, ?, ?, ?, ?, ?)
                                    """,
                            UUID.randomUUID(),
                            userId,
                            tenantId,
                            permission,
                            effect,
                            ownerId
                    )
            );
        });
    }

    protected void removeOverride(
            UUID userId,
            UUID tenantId,
            String permission
    ) {

        jdbc.update(
                """
                        DELETE FROM access_user_overrides
                        WHERE user_id = ?
                          AND tenant_id = ?
                          AND permission_code = ?
                        """,
                userId,
                tenantId,
                permission
        );
    }

    // ========================================================
    // EXPIRACAO
    // ========================================================

    protected void expireGrant(
            UUID grantId
    ) {

        assertEquals(
                1,
                jdbc.update(
                        """
                                UPDATE access_support_grants
                                SET created_at =
                                    now() - interval '2 hours',
                                    expires_at =
                                    now() - interval '1 hour'
                                WHERE id = ?
                                """,
                        grantId
                )
        );
    }

    // ========================================================
    // FIXTURES DE BANCO
    // ========================================================

    protected UUID createUser() {

        UUID id = UUID.randomUUID();

        assertEquals(
                1,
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
                        id,
                        "support-" + id + "@spaflow.test",
                        "hash-ficticio-apenas-para-teste",
                        "Usuario de suporte"
                )
        );

        return id;
    }

    protected UUID createTenant() {

        UUID id = UUID.randomUUID();

        assertEquals(
                1,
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
                                    ?, ?, ?, 'ACTIVE',
                                    'America/Sao_Paulo'
                                )
                                """,
                        id,
                        "Spa de teste",
                        "support-" + id
                )
        );

        return id;
    }

    protected void createPlatformMembership(
            UUID userId,
            String role
    ) {

        UUID roleId = jdbc.queryForObject(
                """
                        SELECT id
                        FROM access_roles
                        WHERE tenant_id IS NULL
                          AND code = ?
                        """,
                UUID.class,
                role
        );

        assertNotNull(roleId);

        assertEquals(
                1,
                jdbc.update(
                        """
                                INSERT INTO platform_access_memberships (
                                    user_id,
                                    role_id,
                                    status
                                )
                                VALUES (?, ?, 'ACTIVE')
                                """,
                        userId,
                        roleId
                )
        );
    }

    // ========================================================
    // INFRAESTRUTURA TRANSACIONAL
    // ========================================================

    protected TransactionTemplate newTransactionTemplate() {

        return new TransactionTemplate(
                transactionManager
        );
    }
}
