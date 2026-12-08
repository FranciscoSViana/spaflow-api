package com.spaflow.notification.support;

import com.spaflow.shared.security.PermissionAuthorizationService;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

public abstract class NotificationSecurityIntegrationTestSupport extends NotificationIntegrationTestSupport {

    protected static final String BASE_URL = "/api/v1/notifications";

    protected static final String PREFERENCES_URL = BASE_URL + "/preferences";

    protected static final String TEMPLATES_URL = BASE_URL + "/templates";

    protected static final String PREFERENCES_READ = "tenant.notification.preferences.read";

    protected static final String PREFERENCES_MANAGE = "tenant.notification.preferences.manage";

    protected static final String TEMPLATES_READ = "tenant.notification.templates.read";

    protected static final String TEMPLATES_MANAGE = "tenant.notification.templates.manage";

    protected static final String OUTBOX_READ = "tenant.notification.outbox.read";

    private static final String TENANT_ROLE = "TENANT_STAFF";

    private static final String TENANT_AUTHORITY = "ROLE_TENANT_STAFF";

    private static final List<String> READ_PERMISSIONS =
            List.of(
                    PREFERENCES_READ,
                    TEMPLATES_READ,
                    OUTBOX_READ
            );

    private static final List<String> MANAGE_PERMISSIONS =
            List.of(
                    PREFERENCES_MANAGE,
                    TEMPLATES_MANAGE
            );

    @Autowired
    private PermissionAuthorizationService authorization;

    protected Fixture tenantA;

    protected Fixture tenantB;

    protected UUID managerA;

    protected UUID managerB;

    protected UUID readerA;

    protected UUID readerB;

    protected UUID restrictedUserA;

    @BeforeEach
    void initializeNotificationSecurity() {

        tenantA = createFixture();

        tenantB = createFixture();

        managerA = createNotificationUser(
                tenantA.tenantId()
        );

        managerB = createNotificationUser(
                tenantB.tenantId()
        );

        readerA = createNotificationUser(
                tenantA.tenantId()
        );

        readerB = createNotificationUser(
                tenantB.tenantId()
        );

        restrictedUserA = createNotificationUser(
                tenantA.tenantId()
        );

        grantReadPermissions(
                managerA,
                tenantA.tenantId()
        );

        grantReadPermissions(
                managerB,
                tenantB.tenantId()
        );

        grantReadPermissions(
                readerA,
                tenantA.tenantId()
        );

        grantReadPermissions(
                readerB,
                tenantB.tenantId()
        );

        grantManagePermissions(
                managerA,
                tenantA.tenantId()
        );

        grantManagePermissions(
                managerB,
                tenantB.tenantId()
        );

        validateSecurityFixtures();
    }

    protected UUID createNotificationUser(
            UUID tenantId
    ) {

        UUID userId = UUID.randomUUID();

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
                userId + "@example.test",
                "test-only",
                "Notification Integration User"
        );

        assertThat(insertedUser)
                .as("Criação do usuário de integração")
                .isEqualTo(1);

        int insertedMembership = jdbc.update(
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
                TENANT_ROLE
        );

        assertThat(insertedMembership)
                .as("Criação da associação ao tenant")
                .isEqualTo(1);

        return userId;
    }

    protected void grantNotificationPermission(
            UUID userId,
            UUID tenantId,
            String permission
    ) {

        savePermissionOverride(
                userId,
                tenantId,
                permission,
                "ALLOW"
        );
    }

    protected void denyNotificationPermission(
            UUID userId,
            UUID tenantId,
            String permission
    ) {

        savePermissionOverride(
                userId,
                tenantId,
                permission,
                "DENY"
        );

        assertPermission(
                userId,
                tenantId,
                permission,
                false
        );
    }

    private void savePermissionOverride(
            UUID userId,
            UUID tenantId,
            String permission,
            String effect
    ) {

        int affected = jdbc.update(
                """
                        INSERT INTO access_user_overrides (
                            user_id,
                            tenant_id,
                            permission_code,
                            effect
                        )
                        VALUES (?, ?, ?, ?)
                        ON CONFLICT (
                            user_id,
                            tenant_id,
                            permission_code
                        )
                        WHERE tenant_id IS NOT NULL
                        DO UPDATE SET
                            effect = EXCLUDED.effect
                        """,
                userId,
                tenantId,
                permission,
                effect
        );

        assertThat(affected)
                .as(
                        "Override %s para a permissão %s",
                        effect,
                        permission
                )
                .isEqualTo(1);
    }

    private void grantReadPermissions(
            UUID userId,
            UUID tenantId
    ) {

        for (String permission : READ_PERMISSIONS) {

            grantNotificationPermission(
                    userId,
                    tenantId,
                    permission
            );
        }
    }

    private void grantManagePermissions(
            UUID userId,
            UUID tenantId
    ) {

        for (String permission : MANAGE_PERMISSIONS) {

            grantNotificationPermission(
                    userId,
                    tenantId,
                    permission
            );
        }
    }

    protected RequestPostProcessor identity(
            UUID userId,
            UUID tenantId
    ) {

        return jwt()
                .jwt(token -> token
                        .subject(userId.toString())
                        .claim(
                                "tenant_id",
                                tenantId.toString()
                        )
                        .claim(
                                "role",
                                TENANT_ROLE
                        )
                )
                .authorities(
                        new SimpleGrantedAuthority(
                                TENANT_AUTHORITY
                        )
                );
    }

    protected RequestPostProcessor managerAIdentity() {

        return identity(
                managerA,
                tenantA.tenantId()
        );
    }

    protected RequestPostProcessor managerBIdentity() {

        return identity(
                managerB,
                tenantB.tenantId()
        );
    }

    protected RequestPostProcessor readerAIdentity() {

        return identity(
                readerA,
                tenantA.tenantId()
        );
    }

    protected RequestPostProcessor readerBIdentity() {

        return identity(
                readerB,
                tenantB.tenantId()
        );
    }

    protected RequestPostProcessor restrictedIdentity() {

        return identity(
                restrictedUserA,
                tenantA.tenantId()
        );
    }

    private JwtAuthenticationToken authentication(
            UUID userId,
            UUID tenantId
    ) {

        Instant now = Instant.now();

        Jwt token = Jwt.withTokenValue(
                        "notification-integration-test"
                )
                .header("alg", "RS256")
                .subject(userId.toString())
                .claim(
                        "tenant_id",
                        tenantId.toString()
                )
                .claim(
                        "role",
                        TENANT_ROLE
                )
                .issuedAt(now)
                .expiresAt(now.plusSeconds(300))
                .build();

        return new JwtAuthenticationToken(
                token,
                List.of(
                        new SimpleGrantedAuthority(
                                TENANT_AUTHORITY
                        )
                )
        );
    }

    private void validateSecurityFixtures() {

        validateManager(
                managerA,
                tenantA.tenantId()
        );

        validateManager(
                managerB,
                tenantB.tenantId()
        );

        validateReader(
                readerA,
                tenantA.tenantId()
        );

        validateReader(
                readerB,
                tenantB.tenantId()
        );

        validateRestrictedUser(
                restrictedUserA,
                tenantA.tenantId()
        );

        assertPermission(
                managerA,
                tenantB.tenantId(),
                PREFERENCES_READ,
                false
        );

        assertPermission(
                managerB,
                tenantA.tenantId(),
                TEMPLATES_MANAGE,
                false
        );
    }

    private void validateManager(
            UUID userId,
            UUID tenantId
    ) {

        for (String permission : READ_PERMISSIONS) {

            assertPermission(
                    userId,
                    tenantId,
                    permission,
                    true
            );
        }

        for (String permission : MANAGE_PERMISSIONS) {

            assertPermission(
                    userId,
                    tenantId,
                    permission,
                    true
            );
        }
    }

    private void validateReader(
            UUID userId,
            UUID tenantId
    ) {

        for (String permission : READ_PERMISSIONS) {

            assertPermission(
                    userId,
                    tenantId,
                    permission,
                    true
            );
        }

        for (String permission : MANAGE_PERMISSIONS) {

            assertPermission(
                    userId,
                    tenantId,
                    permission,
                    false
            );
        }
    }

    private void validateRestrictedUser(
            UUID userId,
            UUID tenantId
    ) {

        for (String permission : READ_PERMISSIONS) {

            assertPermission(
                    userId,
                    tenantId,
                    permission,
                    false
            );
        }

        for (String permission : MANAGE_PERMISSIONS) {

            assertPermission(
                    userId,
                    tenantId,
                    permission,
                    false
            );
        }
    }

    private void assertPermission(
            UUID userId,
            UUID tenantId,
            String permission,
            boolean expected
    ) {

        boolean allowed = authorization.can(
                authentication(
                        userId,
                        tenantId
                ),
                permission,
                tenantId
        );

        assertThat(allowed)
                .as(
                        "RBAC: user=%s, tenant=%s, "
                                + "permission=%s, expected=%s",
                        userId,
                        tenantId,
                        permission,
                        expected
                )
                .isEqualTo(expected);
    }

    protected String preferenceRequest(
            boolean enabled
    ) {

        return """
                {
                    "eventType": "BOOKING_CONFIRMED",
                    "channel": "EMAIL",
                    "enabled": %s
                }
                """.formatted(enabled);
    }

    protected String templateRequest() {

        return """
                {
                    "eventType": "BOOKING_CONFIRMED",
                    "channel": "EMAIL",
                    "subject": "Agendamento confirmado",
                    "body": "Olá, {{customerName}}!"
                }
                """;
    }

    protected long countAuditEntries(
            UUID tenantId
    ) {

        Long count = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM notification_admin_audit
                        WHERE tenant_id = ?
                        """,
                Long.class,
                tenantId
        );

        return count == null ? 0L : count;
    }
}
