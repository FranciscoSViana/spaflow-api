package com.spaflow.access.adapter.out.persistence;

import com.spaflow.access.application.port.out.TenantPermissionCatalogPort;
import com.spaflow.shared.support.TestJwtKeys;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.HashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Testcontainers
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.AFTER_CLASS
)
class JdbcTenantPermissionCatalogAdapterIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> postgres =
            new PostgreSQLContainer<>("postgres:17")
                    .withDatabaseName("spaflow_permission_catalog_test")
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
    private TenantPermissionCatalogPort catalog;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void shouldReturnNonEmptyTenantPermissionCatalog() {

        List<String> result =
                catalog.findTenantPermissionCodes();

        assertFalse(result.isEmpty());
    }

    @Test
    void shouldReturnOnlyTenantPermissions() {

        List<String> result =
                catalog.findTenantPermissionCodes();

        assertTrue(
                result.stream()
                        .allMatch(code -> code.startsWith("tenant."))
        );
    }

    @Test
    void shouldExcludePlatformPermissions() {

        List<String> result =
                catalog.findTenantPermissionCodes();

        List<String> platformPermissions =
                jdbc.queryForList(
                        """
                                SELECT code
                                FROM access_permissions
                                WHERE scope = 'PLATFORM'
                                """,
                        String.class
                );

        assertFalse(platformPermissions.isEmpty());

        assertTrue(
                platformPermissions.stream()
                        .noneMatch(result::contains)
        );
    }

    @Test
    void shouldReturnCompleteTenantCatalog() {

        List<String> expected = jdbc.queryForList(
                """
                        SELECT code
                        FROM access_permissions
                        WHERE scope = 'TENANT'
                        """,
                String.class
        );

        List<String> result =
                catalog.findTenantPermissionCodes();

        assertEquals(
                new HashSet<>(expected),
                new HashSet<>(result)
        );

        assertEquals(expected.size(), result.size());
    }

    @Test
    void shouldReturnSortedPermissions() {

        List<String> result =
                catalog.findTenantPermissionCodes();

        assertEquals(
                result.stream().sorted().toList(),
                result
        );
    }

    @Test
    void shouldReturnUniquePermissions() {

        List<String> result =
                catalog.findTenantPermissionCodes();

        assertEquals(
                result.size(),
                new HashSet<>(result).size()
        );
    }

    @Test
    void shouldReturnImmutablePermissions() {

        List<String> result =
                catalog.findTenantPermissionCodes();

        assertThrows(
                UnsupportedOperationException.class,
                () -> result.add("tenant.invalid.permission")
        );
    }

    @Test
    void shouldIncludeCatalogPermissions() {

        List<String> result =
                catalog.findTenantPermissionCodes();

        assertTrue(result.contains("tenant.services.read"));

        assertTrue(result.contains("tenant.services.manage"));
    }

    @Test
    void shouldIncludeProfessionalPermissions() {

        List<String> result =
                catalog.findTenantPermissionCodes();

        assertTrue(
                result.contains("tenant.professionals.read")
        );

        assertTrue(
                result.contains("tenant.professionals.manage")
        );
    }

    @Test
    void shouldIncludeAvailabilityPermissions() {

        List<String> result =
                catalog.findTenantPermissionCodes();

        assertTrue(
                result.contains("tenant.availability.read")
        );

        assertTrue(
                result.contains("tenant.availability.manage")
        );
    }
}
