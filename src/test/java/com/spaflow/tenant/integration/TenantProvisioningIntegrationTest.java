package com.spaflow.tenant.integration;

import com.spaflow.shared.support.TestJwtKeys;
import com.spaflow.tenant.application.exception.TenantAlreadyExistsException;
import com.spaflow.tenant.application.port.in.CreateTenantUseCase;
import com.spaflow.tenant.application.port.out.TenantAccessProvisioningPort;
import com.spaflow.tenant.domain.model.Tenant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "spaflow.public-booking.verification.outbox.enabled=false",
        "spaflow.security.audit.outbox.scheduler-enabled=false"
})
@Testcontainers
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.AFTER_CLASS
)
class TenantProvisioningIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> postgres =
            new PostgreSQLContainer<>("postgres:17")
                    .withDatabaseName("spaflow_provisioning_test")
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
    private CreateTenantUseCase createTenant;

    @Autowired
    private TenantAccessProvisioningPort accessProvisioning;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TransactionTemplate transactions;

    // PROV-01

    @Test
    void shouldPersistNewTenant() {

        Tenant tenant = createFixture();

        assertEquals(
                1L,
                count(
                        """
                                SELECT COUNT(*)
                                FROM tenants
                                WHERE id = ?
                                  AND slug = ?
                                """,
                        tenant.getId(),
                        tenant.getSlug()
                )
        );
    }

    // PROV-02

    @Test
    void shouldPersistDefaultTenantSettings() {

        Tenant tenant = createFixture();

        Map<String, Object> settings = jdbc.queryForMap(
                """
                        SELECT
                            public_name,
                            logo_url,
                            primary_color,
                            secondary_color,
                            whatsapp_phone,
                            contact_email,
                            payment_policy,
                            pending_ttl_minutes,
                            public_booking_enabled,
                            address_json::text AS address_json,
                            booking_policy_json::text AS booking_policy_json
                        FROM tenant_settings
                        WHERE tenant_id = ?
                        """,
                tenant.getId()
        );

        assertEquals(
                tenant.getName(),
                settings.get("public_name")
        );

        assertEquals(
                "NONE",
                settings.get("payment_policy")
        );

        assertEquals(
                30,
                settings.get("pending_ttl_minutes")
        );

        assertEquals(
                Boolean.FALSE,
                settings.get("public_booking_enabled")
        );

        assertEquals(
                "{}",
                settings.get("address_json")
        );

        assertEquals(
                "{}",
                settings.get("booking_policy_json")
        );

        assertNull(settings.get("logo_url"));
        assertNull(settings.get("primary_color"));
        assertNull(settings.get("secondary_color"));
        assertNull(settings.get("whatsapp_phone"));
        assertNull(settings.get("contact_email"));
    }

    // PROV-03

    @Test
    void shouldProvisionFourProtectedSystemRoles() {

        Tenant tenant = createFixture();

        assertEquals(
                4L,
                countRoles(tenant.getId())
        );

        assertEquals(
                4L,
                count(
                        """
                                SELECT COUNT(*)
                                FROM access_roles
                                WHERE tenant_id = ?
                                  AND system_role = TRUE
                                  AND protected_role = TRUE
                                  AND code IN (
                                      'TENANT_OWNER',
                                      'TENANT_ADMIN',
                                      'TENANT_MANAGER',
                                      'TENANT_STAFF'
                                  )
                                """,
                        tenant.getId()
                )
        );
    }

    // PROV-04

    @Test
    void shouldProvisionExpectedPermissionMatrix() {

        Tenant tenant = createFixture();

        assertPermissionMatrix(tenant.getId());
    }

    // PROV-05

    @Test
    void shouldRejectDuplicateSlugWithoutAdditionalRecords() {

        Tenant tenant = createFixture();

        long tenantsBefore = count(
                "SELECT COUNT(*) FROM tenants"
        );

        long settingsBefore = count(
                "SELECT COUNT(*) FROM tenant_settings"
        );

        long rolesBefore = count(
                "SELECT COUNT(*) FROM access_roles"
        );

        long permissionsBefore = count(
                "SELECT COUNT(*) FROM access_role_permissions"
        );

        assertThrows(
                TenantAlreadyExistsException.class,
                () -> createTenant.execute(
                        "Outro estabelecimento",
                        tenant.getSlug(),
                        "America/Sao_Paulo"
                )
        );

        assertEquals(
                tenantsBefore,
                count("SELECT COUNT(*) FROM tenants")
        );

        assertEquals(
                settingsBefore,
                count("SELECT COUNT(*) FROM tenant_settings")
        );

        assertEquals(
                rolesBefore,
                count("SELECT COUNT(*) FROM access_roles")
        );

        assertEquals(
                permissionsBefore,
                count("SELECT COUNT(*) FROM access_role_permissions")
        );
    }

    // PROV-06

    @Test
    void shouldRollbackTenantWhenSettingsPersistenceFails() {

        String slug = newSlug();

        String name = "PROV Settings Failure";

        long tenantsBefore = count(
                "SELECT COUNT(*) FROM tenants"
        );

        long settingsBefore = count(
                "SELECT COUNT(*) FROM tenant_settings"
        );

        long rolesBefore = count(
                "SELECT COUNT(*) FROM access_roles"
        );

        long permissionsBefore = count(
                "SELECT COUNT(*) FROM access_role_permissions"
        );

        jdbc.execute(
                """
                        ALTER TABLE tenant_settings
                        ADD CONSTRAINT ck_test_provisioning_settings_failure
                        CHECK (
                            public_name <> 'PROV Settings Failure'
                        )
                        """
        );

        try {

            assertThrows(
                    DataIntegrityViolationException.class,
                    () -> createTenant.execute(
                            name,
                            slug,
                            "America/Sao_Paulo"
                    )
            );

            assertTenantDoesNotExist(slug);

            assertEquals(
                    tenantsBefore,
                    count("SELECT COUNT(*) FROM tenants")
            );

            assertEquals(
                    settingsBefore,
                    count("SELECT COUNT(*) FROM tenant_settings")
            );

            assertEquals(
                    rolesBefore,
                    count("SELECT COUNT(*) FROM access_roles")
            );

            assertEquals(
                    permissionsBefore,
                    count("SELECT COUNT(*) FROM access_role_permissions")
            );

        } finally {

            jdbc.execute(
                    """
                            ALTER TABLE tenant_settings
                            DROP CONSTRAINT IF EXISTS
                                ck_test_provisioning_settings_failure
                            """
            );
        }
    }

    // PROV-07

    @Test
    void shouldRollbackTenantAndSettingsWhenRoleProvisioningFails() {

        String slug = newSlug();

        long tenantsBefore = count(
                "SELECT COUNT(*) FROM tenants"
        );

        long settingsBefore = count(
                "SELECT COUNT(*) FROM tenant_settings"
        );

        long rolesBefore = count(
                "SELECT COUNT(*) FROM access_roles"
        );

        long permissionsBefore = count(
                "SELECT COUNT(*) FROM access_role_permissions"
        );

        jdbc.execute(
                """
                        ALTER TABLE access_roles
                        ADD CONSTRAINT ck_test_provisioning_role_failure
                        CHECK (
                            code <> 'TENANT_STAFF'
                        ) NOT VALID
                        """
        );

        try {

            assertThrows(
                    DataIntegrityViolationException.class,
                    () -> createTenant.execute(
                            "PROV Role Failure",
                            slug,
                            "America/Sao_Paulo"
                    )
            );

            assertTenantDoesNotExist(slug);

            assertEquals(
                    tenantsBefore,
                    count("SELECT COUNT(*) FROM tenants")
            );

            assertEquals(
                    settingsBefore,
                    count("SELECT COUNT(*) FROM tenant_settings")
            );

            assertEquals(
                    rolesBefore,
                    count("SELECT COUNT(*) FROM access_roles")
            );

            assertEquals(
                    permissionsBefore,
                    count("SELECT COUNT(*) FROM access_role_permissions")
            );

        } finally {

            jdbc.execute(
                    """
                            ALTER TABLE access_roles
                            DROP CONSTRAINT IF EXISTS
                                ck_test_provisioning_role_failure
                            """
            );
        }
    }

    // PROV-08

    @Test
    void shouldProvisionAccessRolesIdempotently() {

        Tenant tenant = createFixture();

        long rolesBefore = countRoles(
                tenant.getId()
        );

        long permissionsBefore = countPermissions(
                tenant.getId()
        );

        var roleIdsBefore = jdbc.queryForList(
                """
                        SELECT id
                        FROM access_roles
                        WHERE tenant_id = ?
                        ORDER BY id
                        """,
                UUID.class,
                tenant.getId()
        );

        transactions.executeWithoutResult(
                status -> accessProvisioning.provision(
                        tenant.getId()
                )
        );

        assertEquals(
                rolesBefore,
                countRoles(tenant.getId())
        );

        assertEquals(
                permissionsBefore,
                countPermissions(tenant.getId())
        );

        var roleIdsAfter = jdbc.queryForList(
                """
                        SELECT id
                        FROM access_roles
                        WHERE tenant_id = ?
                        ORDER BY id
                        """,
                UUID.class,
                tenant.getId()
        );

        assertEquals(
                roleIdsBefore,
                roleIdsAfter
        );

        assertPermissionMatrix(tenant.getId());
    }

    // PROV-09

    @Test
    void shouldProvisionIndependentTenants() {

        Tenant tenantA = createTenant.execute(
                "Spa Provisioning A",
                newSlug(),
                "America/Sao_Paulo"
        );

        Tenant tenantB = createTenant.execute(
                "Spa Provisioning B",
                newSlug(),
                "America/Sao_Paulo"
        );

        assertNotEquals(
                tenantA.getId(),
                tenantB.getId()
        );

        assertEquals(
                "Spa Provisioning A",
                publicName(tenantA.getId())
        );

        assertEquals(
                "Spa Provisioning B",
                publicName(tenantB.getId())
        );

        assertEquals(
                4L,
                countRoles(tenantA.getId())
        );

        assertEquals(
                4L,
                countRoles(tenantB.getId())
        );

        assertPermissionMatrix(tenantA.getId());
        assertPermissionMatrix(tenantB.getId());

        var rolesA = jdbc.queryForList(
                """
                        SELECT id
                        FROM access_roles
                        WHERE tenant_id = ?
                        """,
                UUID.class,
                tenantA.getId()
        );

        var rolesB = jdbc.queryForList(
                """
                        SELECT id
                        FROM access_roles
                        WHERE tenant_id = ?
                        """,
                UUID.class,
                tenantB.getId()
        );

        assertTrue(
                java.util.Collections.disjoint(
                        rolesA,
                        rolesB
                )
        );
    }

    // PROV-10

    @Test
    void shouldHaveMigrationV040Installed() {

        assertEquals(
                1L,
                count(
                        """
                                SELECT COUNT(*)
                                FROM flyway_schema_history
                                WHERE version = '040'
                                  AND success = TRUE
                                """
                )
        );
    }

    // ========================================================
    // HELPERS
    // ========================================================

    private Tenant createFixture() {

        return createTenant.execute(
                "Spa Provisioning Test",
                newSlug(),
                "America/Sao_Paulo"
        );
    }

    private String newSlug() {

        return "prov-" + UUID.randomUUID();
    }

    private void assertTenantDoesNotExist(String slug) {

        assertEquals(
                0L,
                count(
                        """
                                SELECT COUNT(*)
                                FROM tenants
                                WHERE slug = ?
                                """,
                        slug
                )
        );
    }

    private String publicName(UUID tenantId) {

        return jdbc.queryForObject(
                """
                        SELECT public_name
                        FROM tenant_settings
                        WHERE tenant_id = ?
                        """,
                String.class,
                tenantId
        );
    }

    private long countRoles(UUID tenantId) {

        return count(
                """
                        SELECT COUNT(*)
                        FROM access_roles
                        WHERE tenant_id = ?
                        """,
                tenantId
        );
    }

    private long countPermissions(UUID tenantId) {

        return count(
                """
                        SELECT COUNT(*)
                        FROM access_role_permissions arp
                        JOIN access_roles ar
                          ON ar.id = arp.role_id
                        WHERE ar.tenant_id = ?
                        """,
                tenantId
        );
    }

    private long countRolePermissions(
            UUID tenantId,
            String roleCode
    ) {

        return count(
                """
                        SELECT COUNT(*)
                        FROM access_role_permissions arp
                        JOIN access_roles ar
                          ON ar.id = arp.role_id
                        WHERE ar.tenant_id = ?
                          AND ar.code = ?
                        """,
                tenantId,
                roleCode
        );
    }

    private void assertPermissionMatrix(UUID tenantId) {

        assertEquals(
                0L,
                countRolePermissions(
                        tenantId,
                        "TENANT_OWNER"
                )
        );

        assertEquals(
                36L,
                countRolePermissions(
                        tenantId,
                        "TENANT_ADMIN"
                )
        );

        assertEquals(
                17L,
                countRolePermissions(
                        tenantId,
                        "TENANT_MANAGER"
                )
        );

        assertEquals(
                8L,
                countRolePermissions(
                        tenantId,
                        "TENANT_STAFF"
                )
        );

        assertEquals(
                61L,
                countPermissions(tenantId)
        );

        // ========================================================
        // FINANCIAL AND SECURITY PERMISSIONS
        // ========================================================

        assertEquals(
                0L,
                count(
                        """
                                SELECT COUNT(*)
                                FROM access_role_permissions arp
                                JOIN access_roles ar
                                  ON ar.id = arp.role_id
                                WHERE ar.tenant_id = ?
                                  AND ar.code = 'TENANT_ADMIN'
                                  AND arp.permission_code IN (
                                      'tenant.roles.manage',
                                      'tenant.finance.payment.execute',
                                      'tenant.finance.refund.execute',
                                      'tenant.finance.expense.reversal.execute'
                                  )
                                """,
                        tenantId
                ),
                "TENANT_ADMIN must not receive sensitive permissions"
        );

        assertEquals(
                1L,
                count(
                        """
                                SELECT COUNT(*)
                                FROM access_role_permissions arp
                                JOIN access_roles ar
                                  ON ar.id = arp.role_id
                                WHERE ar.tenant_id = ?
                                  AND ar.code = 'TENANT_ADMIN'
                                  AND arp.permission_code =
                                      'tenant.finance.discount.manage'
                                """,
                        tenantId
                ),
                "TENANT_ADMIN must receive discount management permission"
        );

        // ========================================================
        // NOTIFICATION PERMISSIONS - V054
        // ========================================================

        assertEquals(
                5L,
                count(
                        """
                                SELECT COUNT(DISTINCT arp.permission_code)
                                FROM access_role_permissions arp
                                JOIN access_roles ar
                                  ON ar.id = arp.role_id
                                JOIN access_permissions ap
                                  ON ap.code = arp.permission_code
                                WHERE ar.tenant_id = ?
                                  AND ar.code = 'TENANT_ADMIN'
                                  AND ap.scope = 'TENANT'
                                  AND arp.permission_code IN (
                                      'tenant.notification.preferences.read',
                                      'tenant.notification.preferences.manage',
                                      'tenant.notification.templates.read',
                                      'tenant.notification.templates.manage',
                                      'tenant.notification.outbox.read'
                                  )
                                """,
                        tenantId
                ),
                "TENANT_ADMIN must receive all notification permissions"
        );

        assertEquals(
                0L,
                count(
                        """
                                SELECT COUNT(*)
                                FROM access_role_permissions arp
                                JOIN access_roles ar
                                  ON ar.id = arp.role_id
                                WHERE ar.tenant_id = ?
                                  AND ar.code IN (
                                      'TENANT_MANAGER',
                                      'TENANT_STAFF'
                                  )
                                  AND arp.permission_code
                                      LIKE 'tenant.notification.%'
                                """,
                        tenantId
                ),
                "Manager and staff must not receive notification permissions"
        );

        // ========================================================
        // DASHBOARD AND REPORT PERMISSIONS - V057
        // ========================================================

        assertEquals(
                5L,
                count(
                        """
                                SELECT COUNT(DISTINCT arp.permission_code)
                                FROM access_role_permissions arp
                                JOIN access_roles ar
                                  ON ar.id = arp.role_id
                                JOIN access_permissions ap
                                  ON ap.code = arp.permission_code
                                WHERE ar.tenant_id = ?
                                  AND ar.code = 'TENANT_ADMIN'
                                  AND ap.scope = 'TENANT'
                                  AND arp.permission_code IN (
                                      'tenant.dashboard.operational.read',
                                      'tenant.dashboard.financial.read',
                                      'tenant.dashboard.performance.read',
                                      'tenant.reports.operational.read',
                                      'tenant.reports.financial.read'
                                  )
                                """,
                        tenantId
                ),
                "TENANT_ADMIN must receive all V057 permissions"
        );

        assertEquals(
                0L,
                count(
                        """
                                SELECT COUNT(*)
                                FROM access_role_permissions arp
                                JOIN access_roles ar
                                  ON ar.id = arp.role_id
                                WHERE ar.tenant_id = ?
                                  AND ar.code IN (
                                      'TENANT_MANAGER',
                                      'TENANT_STAFF'
                                  )
                                  AND arp.permission_code IN (
                                      'tenant.dashboard.operational.read',
                                      'tenant.dashboard.financial.read',
                                      'tenant.dashboard.performance.read',
                                      'tenant.reports.operational.read',
                                      'tenant.reports.financial.read'
                                  )
                                """,
                        tenantId
                ),
                "Manager and staff must not receive V057 permissions"
        );

        // ========================================================
        // PRESERVE EXISTING REPORT PERMISSIONS
        // ========================================================

        assertEquals(
                1L,
                count(
                        """
                                SELECT COUNT(*)
                                FROM access_role_permissions arp
                                JOIN access_roles ar
                                  ON ar.id = arp.role_id
                                JOIN access_permissions ap
                                  ON ap.code = arp.permission_code
                                WHERE ar.tenant_id = ?
                                  AND ar.code = 'TENANT_MANAGER'
                                  AND ap.scope = 'TENANT'
                                  AND arp.permission_code = 'tenant.reports.read'
                                """,
                        tenantId
                ),
                "TENANT_MANAGER must preserve existing report permission"
        );

        assertEquals(
                0L,
                count(
                        """
                                SELECT COUNT(*)
                                FROM access_role_permissions arp
                                JOIN access_roles ar
                                  ON ar.id = arp.role_id
                                WHERE ar.tenant_id = ?
                                  AND ar.code = 'TENANT_STAFF'
                                  AND arp.permission_code = 'tenant.reports.read'
                                """,
                        tenantId
                ),
                "TENANT_STAFF must not receive default report permission"
        );

        // ========================================================
        // TENANT PERMISSION SCOPE
        // ========================================================

        assertEquals(
                0L,
                count(
                        """
                                SELECT COUNT(*)
                                FROM access_role_permissions arp
                                JOIN access_roles ar
                                  ON ar.id = arp.role_id
                                JOIN access_permissions ap
                                  ON ap.code = arp.permission_code
                                WHERE ar.tenant_id = ?
                                  AND ar.code IN (
                                      'TENANT_OWNER',
                                      'TENANT_ADMIN',
                                      'TENANT_MANAGER',
                                      'TENANT_STAFF'
                                  )
                                  AND ap.scope <> 'TENANT'
                                """,
                        tenantId
                ),
                "Tenant roles must not receive non-tenant permissions"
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

        return result == null ? 0L : result;
    }
}
