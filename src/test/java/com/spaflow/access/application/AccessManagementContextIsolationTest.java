package com.spaflow.access.application;

import com.spaflow.shared.security.PermissionAuthorizationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class AccessManagementContextIsolationTest {

    private final UUID userId = UUID.randomUUID();

    private final UUID tenantId = UUID.randomUUID();

    private final UUID otherTenantId = UUID.randomUUID();

    private final UUID targetUserId = UUID.randomUUID();

    private final UUID roleId = UUID.randomUUID();

    private JdbcTemplate jdbc;

    private PermissionAuthorizationService authorization;

    private AccessManagementService service;

    @BeforeEach
    void setUp() {

        jdbc = mock(JdbcTemplate.class);

        authorization =
                mock(PermissionAuthorizationService.class);

        service = new AccessManagementService(
                jdbc,
                authorization
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "TENANT_OWNER",
            "TENANT_ADMIN",
            "TENANT_MANAGER",
            "TENANT_STAFF"
    })
    void shouldRejectPlatformRoleAssignmentFromTenantContext(
            String role
    ) {

        var authentication = authentication(
                role,
                "TENANT",
                tenantId
        );

        assertThrows(
                AccessDeniedException.class,
                () -> service.assignPlatformRole(
                        authentication,
                        targetUserId,
                        roleId
                )
        );

        verifyNoInteractions(
                jdbc,
                authorization
        );
    }

    @Test
    void shouldRejectPlatformRoleAssignmentFromCustomerContext() {

        var authentication = authentication(
                "CUSTOMER",
                "CUSTOMER",
                null
        );

        assertThrows(
                AccessDeniedException.class,
                () -> service.assignPlatformRole(
                        authentication,
                        targetUserId,
                        roleId
                )
        );

        verifyNoInteractions(
                jdbc,
                authorization
        );
    }

    @Test
    void shouldRejectUnauthenticatedPlatformRoleAssignment() {

        var authentication = authentication(
                "PLATFORM_OWNER",
                "PLATFORM",
                null
        );

        authentication.setAuthenticated(false);

        assertThrows(
                AccessDeniedException.class,
                () -> service.assignPlatformRole(
                        authentication,
                        targetUserId,
                        roleId
                )
        );

        verifyNoInteractions(
                jdbc,
                authorization
        );
    }

    @Test
    void shouldRejectForgedPlatformContext() {

        var authentication = authentication(
                "PLATFORM_OWNER",
                "TENANT",
                tenantId
        );

        assertThrows(
                AccessDeniedException.class,
                () -> service.assignPlatformRole(
                        authentication,
                        targetUserId,
                        roleId
                )
        );

        verifyNoInteractions(
                jdbc,
                authorization
        );
    }

    @Test
    void shouldRejectPlatformContextContainingTenantId() {

        var authentication = authentication(
                "PLATFORM_OWNER",
                "PLATFORM",
                tenantId
        );

        assertThrows(
                AccessDeniedException.class,
                () -> service.assignPlatformRole(
                        authentication,
                        targetUserId,
                        roleId
                )
        );

        verifyNoInteractions(
                jdbc,
                authorization
        );
    }

    @Test
    void shouldRejectAllTenantMutationsFromCustomerContext() {

        var authentication = authentication(
                "CUSTOMER",
                "CUSTOMER",
                null
        );

        assertAllTenantMutationsDenied(
                authentication,
                tenantId
        );

        verifyNoInteractions(
                jdbc,
                authorization
        );
    }

    @Test
    void shouldRejectAllCrossTenantMutations() {

        var authentication = authentication(
                "TENANT_OWNER",
                "TENANT",
                tenantId
        );

        assertAllTenantMutationsDenied(
                authentication,
                otherTenantId
        );

        verifyNoInteractions(
                jdbc,
                authorization
        );
    }

    @Test
    void shouldRejectTenantMutationsWithoutAuthentication() {

        assertAllTenantMutationsDenied(
                null,
                tenantId
        );

        verifyNoInteractions(
                jdbc,
                authorization
        );
    }

    @Test
    void shouldRejectTenantMutationsWithoutTenantId() {

        var authentication = authentication(
                "TENANT_OWNER",
                "TENANT",
                tenantId
        );

        assertAllTenantMutationsDenied(
                authentication,
                null
        );

        verifyNoInteractions(
                jdbc,
                authorization
        );
    }

    @Test
    void shouldRejectTenantContextWithoutTenantClaim() {

        var authentication = authentication(
                "TENANT_OWNER",
                "TENANT",
                null
        );

        assertAllTenantMutationsDenied(
                authentication,
                tenantId
        );

        verifyNoInteractions(
                jdbc,
                authorization
        );
    }

    @Test
    void shouldRejectMismatchedRoleAndContext() {

        var authentication = authentication(
                "CUSTOMER",
                "TENANT",
                tenantId
        );

        assertAllTenantMutationsDenied(
                authentication,
                tenantId
        );

        verifyNoInteractions(
                jdbc,
                authorization
        );
    }

    @Test
    void shouldRejectTenantOwnerWithoutActiveMembership() {

        var authentication = authentication(
                "TENANT_OWNER",
                "TENANT",
                tenantId
        );

        when(jdbc.queryForObject(
                anyString(),
                eq(Boolean.class),
                eq(tenantId),
                eq(userId)
        )).thenReturn(false);

        assertThrows(
                AccessDeniedException.class,
                () -> service.createTenantRole(
                        authentication,
                        tenantId,
                        "CUSTOM_ROLE",
                        "Custom role"
                )
        );

        verifyNoInteractions(authorization);
    }

    @Test
    void shouldRejectTenantOwnerWithoutPermission() {

        var authentication = authentication(
                "TENANT_OWNER",
                "TENANT",
                tenantId
        );

        when(jdbc.queryForObject(
                anyString(),
                eq(Boolean.class),
                eq(tenantId),
                eq(userId)
        )).thenReturn(true);

        when(authorization.can(
                authentication,
                "tenant.roles.manage",
                tenantId
        )).thenReturn(false);

        assertThrows(
                AccessDeniedException.class,
                () -> service.createTenantRole(
                        authentication,
                        tenantId,
                        "CUSTOM_ROLE",
                        "Custom role"
                )
        );

        verify(authorization).can(
                authentication,
                "tenant.roles.manage",
                tenantId
        );
    }

    private void assertAllTenantMutationsDenied(
            JwtAuthenticationToken authentication,
            UUID requestedTenant
    ) {

        assertAll(

                () -> assertThrows(
                        AccessDeniedException.class,
                        () -> service.createTenantRole(
                                authentication,
                                requestedTenant,
                                "CUSTOM_ROLE",
                                "Custom role"
                        )
                ),

                () -> assertThrows(
                        AccessDeniedException.class,
                        () -> service.setRolePermission(
                                authentication,
                                requestedTenant,
                                roleId,
                                "tenant.roles.manage",
                                true
                        )
                ),

                () -> assertThrows(
                        AccessDeniedException.class,
                        () -> service.assignTenantRole(
                                authentication,
                                requestedTenant,
                                targetUserId,
                                roleId
                        )
                ),

                () -> assertThrows(
                        AccessDeniedException.class,
                        () -> service.revokeTenantRole(
                                authentication,
                                requestedTenant,
                                targetUserId,
                                roleId
                        )
                ),

                () -> assertThrows(
                        AccessDeniedException.class,
                        () -> service.setTenantOverride(
                                authentication,
                                requestedTenant,
                                targetUserId,
                                "tenant.roles.manage",
                                "ALLOW"
                        )
                )
        );
    }

    private JwtAuthenticationToken authentication(
            String role,
            String context,
            UUID tenant
    ) {

        Instant now = Instant.now();

        Jwt.Builder builder = Jwt
                .withTokenValue("test-token")
                .header("alg", "RS256")
                .subject(userId.toString())
                .issuedAt(now)
                .expiresAt(now.plusSeconds(600))
                .claim("role", role)
                .claim("context", context);

        if (tenant != null) {

            builder.claim(
                    "tenant_id",
                    tenant.toString()
            );
        }

        return new JwtAuthenticationToken(
                builder.build(),
                List.of()
        );
    }
}
