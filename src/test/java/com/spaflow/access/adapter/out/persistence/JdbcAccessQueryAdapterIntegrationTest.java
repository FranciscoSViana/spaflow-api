package com.spaflow.access.adapter.out.persistence;

import com.spaflow.access.domain.model.AccessQueryModels.PermissionScope;
import com.spaflow.access.domain.model.AccessQueryModels.RoleSummary;
import com.spaflow.access.domain.model.AccessQueryModels.UserPage;
import com.spaflow.shared.support.TestJwtKeys;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Testcontainers
@Transactional
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.AFTER_CLASS
)
class JdbcAccessQueryAdapterIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> postgres =
            new PostgreSQLContainer<>("postgres:17")
                    .withDatabaseName("spaflow_access_query_test")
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
    private JdbcAccessQueryAdapter adapter;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void shouldExecutePlatformUserQuery() {

        UserPage result =
                adapter.findPlatformUsers(0, 20);

        assertNotNull(result);
        assertNotNull(result.content());
        assertEquals(0, result.page());
        assertEquals(20, result.size());
        assertTrue(result.totalElements() >= 0);
    }

    @Test
    void shouldExecuteTenantUserQuery() {

        UserPage result =
                adapter.findTenantUsers(
                        UUID.randomUUID(),
                        0,
                        20
                );

        assertNotNull(result);
        assertTrue(result.content().isEmpty());
        assertEquals(0, result.totalElements());
        assertEquals(0, result.totalPages());
    }

    @Test
    void shouldReturnOnlyPlatformRoles() {

        var roles = adapter.findPlatformRoles();

        assertFalse(roles.isEmpty());

        roles.forEach(
                role -> assertNull(role.tenantId())
        );
    }

    @Test
    void shouldReturnProtectedPlatformOwnerRole() {

        RoleSummary owner =
                adapter.findPlatformRoles()
                        .stream()
                        .filter(role ->
                                "PLATFORM_OWNER".equals(
                                        role.code()
                                )
                        )
                        .findFirst()
                        .orElseThrow();

        assertTrue(owner.systemRole());
        assertTrue(owner.protectedRole());
        assertNull(owner.tenantId());
    }

    @Test
    void shouldNotReturnRolesForUnknownTenant() {

        var roles =
                adapter.findTenantRoles(
                        UUID.randomUUID()
                );

        assertTrue(roles.isEmpty());
    }

    @Test
    void shouldReturnOnlyPlatformPermissions() {

        var permissions =
                adapter.findPermissions(
                        PermissionScope.PLATFORM
                );

        assertFalse(permissions.isEmpty());

        permissions.forEach(permission -> {

            assertEquals(
                    PermissionScope.PLATFORM,
                    permission.scope()
            );

            assertTrue(
                    permission.code()
                            .startsWith("platform.")
            );
        });
    }

    @Test
    void shouldReturnOnlyTenantPermissions() {

        var permissions =
                adapter.findPermissions(
                        PermissionScope.TENANT
                );

        assertFalse(permissions.isEmpty());

        permissions.forEach(permission -> {

            assertEquals(
                    PermissionScope.TENANT,
                    permission.scope()
            );

            assertTrue(
                    permission.code()
                            .startsWith("tenant.")
            );
        });
    }

    @Test
    void shouldRejectUnknownTenantOwner() {

        boolean result =
                adapter.isActiveTenantOwner(
                        UUID.randomUUID(),
                        UUID.randomUUID()
                );

        assertFalse(result);
    }

    @Test
    void shouldMatchPlatformRoleCount() {

        Long expected = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM access_roles
                        WHERE tenant_id IS NULL
                        """,
                Long.class
        );

        assertNotNull(expected);

        assertEquals(
                expected.longValue(),
                adapter.findPlatformRoles().size()
        );
    }

    @Test
    void shouldMatchPlatformPermissionCount() {

        Long expected = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM access_permissions
                        WHERE scope = 'PLATFORM'
                        """,
                Long.class
        );

        assertNotNull(expected);

        assertEquals(
                expected.longValue(),
                adapter.findPermissions(
                        PermissionScope.PLATFORM
                ).size()
        );
    }

    @Test
    void shouldMatchTenantPermissionCount() {

        Long expected = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM access_permissions
                        WHERE scope = 'TENANT'
                        """,
                Long.class
        );

        assertNotNull(expected);

        assertEquals(
                expected.longValue(),
                adapter.findPermissions(
                        PermissionScope.TENANT
                ).size()
        );
    }

    @Test
    void shouldSupportEmptyPageBeyondLastResult() {

        UserPage result =
                adapter.findPlatformUsers(
                        Integer.MAX_VALUE,
                        100
                );

        assertTrue(result.content().isEmpty());

        assertEquals(
                Integer.MAX_VALUE,
                result.page()
        );

        assertEquals(100, result.size());
    }
}
