package com.spaflow.access.application;

import com.spaflow.access.application.exception.AccessResourceNotFoundException;
import com.spaflow.access.application.port.out.AccessAssignmentQueryPort;
import com.spaflow.access.application.port.out.AccessQueryAuthorizationPort;
import com.spaflow.access.domain.model.AccessAssignmentModels.*;
import com.spaflow.access.domain.model.AccessQueryModels.PermissionScope;
import com.spaflow.access.domain.model.AccessQueryModels.PermissionSummary;
import com.spaflow.access.domain.model.AccessQueryModels.RoleSummary;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AccessAssignmentQueryServiceTest {

    private static final UUID TENANT_ID =
            UUID.randomUUID();

    private static final UUID USER_ID =
            UUID.randomUUID();

    private static final UUID ROLE_ID =
            UUID.randomUUID();

    private static final String PLATFORM_PERMISSION =
            "platform.roles.manage";

    private static final String TENANT_PERMISSION =
            "tenant.roles.manage";

    private AccessQueryAuthorizationPort authorization;

    private AccessAssignmentQueryPort queryPort;

    private Authentication authentication;

    private AccessAssignmentQueryService service;

    @BeforeEach
    void setUp() {

        authorization = mock(
                AccessQueryAuthorizationPort.class
        );

        queryPort = mock(
                AccessAssignmentQueryPort.class
        );

        authentication = mock(Authentication.class);

        service = new AccessAssignmentQueryService(
                authorization,
                queryPort
        );
    }

    @Test
    void shouldReturnPlatformRolePermissions() {

        var permission = platformPermission();

        when(queryPort.platformRoleExists(ROLE_ID))
                .thenReturn(true);

        when(queryPort.findPlatformRolePermissions(ROLE_ID))
                .thenReturn(List.of(permission));

        var result = service.findPlatformRolePermissions(
                authentication, ROLE_ID
        );

        assertNull(result.tenantId());
        assertEquals(ROLE_ID, result.roleId());
        assertEquals(
                List.of(permission),
                result.permissions()
        );

        var order = inOrder(
                authorization, queryPort
        );

        order.verify(authorization)
                .requirePlatformOwner(
                        authentication,
                        PLATFORM_PERMISSION
                );

        order.verify(queryPort)
                .platformRoleExists(ROLE_ID);

        order.verify(queryPort)
                .findPlatformRolePermissions(ROLE_ID);
    }

    @Test
    void shouldRejectUnauthorizedPlatformRoleQuery() {

        doThrow(new AccessDeniedException("Denied"))
                .when(authorization)
                .requirePlatformOwner(
                        authentication,
                        PLATFORM_PERMISSION
                );

        assertThrows(
                AccessDeniedException.class,
                () -> service.findPlatformRolePermissions(
                        authentication, ROLE_ID
                )
        );

        verifyNoInteractions(queryPort);
    }

    @Test
    void shouldRejectUnknownPlatformRole() {

        assertThrows(
                AccessResourceNotFoundException.class,
                () -> service.findPlatformRolePermissions(
                        authentication, ROLE_ID
                )
        );

        verify(queryPort, never())
                .findPlatformRolePermissions(any());
    }

    @Test
    void shouldRejectNullPlatformRole() {

        assertThrows(
                AccessResourceNotFoundException.class,
                () -> service.findPlatformRolePermissions(
                        authentication, null
                )
        );

        verifyNoInteractions(queryPort);
    }

    @Test
    void shouldReturnEmptyPlatformRolePermissions() {

        when(queryPort.platformRoleExists(ROLE_ID))
                .thenReturn(true);

        when(queryPort.findPlatformRolePermissions(ROLE_ID))
                .thenReturn(List.of());

        assertTrue(
                service.findPlatformRolePermissions(
                        authentication, ROLE_ID
                ).permissions().isEmpty()
        );
    }

    @Test
    void shouldReturnTenantRolePermissions() {

        var permission = tenantPermission();

        when(queryPort.tenantRoleExists(
                TENANT_ID, ROLE_ID
        )).thenReturn(true);

        when(queryPort.findTenantRolePermissions(
                TENANT_ID, ROLE_ID
        )).thenReturn(List.of(permission));

        var result = service.findTenantRolePermissions(
                authentication, TENANT_ID, ROLE_ID
        );

        assertEquals(TENANT_ID, result.tenantId());
        assertEquals(ROLE_ID, result.roleId());

        assertEquals(
                List.of(permission),
                result.permissions()
        );

        var order = inOrder(
                authorization, queryPort
        );

        order.verify(authorization)
                .requireTenantOwner(
                        authentication, TENANT_ID
                );

        order.verify(queryPort)
                .tenantRoleExists(TENANT_ID, ROLE_ID);

        order.verify(queryPort)
                .findTenantRolePermissions(
                        TENANT_ID, ROLE_ID
                );
    }

    @Test
    void shouldRejectUnauthorizedTenantRoleQuery() {

        denyTenant();

        assertThrows(
                AccessDeniedException.class,
                () -> service.findTenantRolePermissions(
                        authentication, TENANT_ID, ROLE_ID
                )
        );

        verifyNoInteractions(queryPort);
    }

    @Test
    void shouldRejectRoleOutsideTenant() {

        when(queryPort.tenantRoleExists(
                TENANT_ID, ROLE_ID
        )).thenReturn(false);

        assertThrows(
                AccessResourceNotFoundException.class,
                () -> service.findTenantRolePermissions(
                        authentication, TENANT_ID, ROLE_ID
                )
        );

        verify(queryPort, never())
                .findTenantRolePermissions(any(), any());
    }

    @Test
    void shouldRejectNullTenantRole() {

        assertThrows(
                AccessResourceNotFoundException.class,
                () -> service.findTenantRolePermissions(
                        authentication, TENANT_ID, null
                )
        );

        verifyNoInteractions(queryPort);
    }

    @Test
    void shouldReturnEmptyTenantRolePermissions() {

        when(queryPort.tenantRoleExists(
                TENANT_ID, ROLE_ID
        )).thenReturn(true);

        when(queryPort.findTenantRolePermissions(
                TENANT_ID, ROLE_ID
        )).thenReturn(List.of());

        assertTrue(
                service.findTenantRolePermissions(
                        authentication, TENANT_ID, ROLE_ID
                ).permissions().isEmpty()
        );
    }

    @Test
    void shouldReturnTenantUserRoles() {

        var role = tenantRole();

        allowMembership();

        when(queryPort.findTenantUserRoles(
                TENANT_ID, USER_ID
        )).thenReturn(List.of(role));

        var result = service.findTenantUserRoles(
                authentication, TENANT_ID, USER_ID
        );

        assertEquals(TENANT_ID, result.tenantId());
        assertEquals(USER_ID, result.userId());
        assertEquals(List.of(role), result.roles());

        var order = inOrder(
                authorization, queryPort
        );

        order.verify(authorization)
                .requireTenantOwner(
                        authentication, TENANT_ID
                );

        order.verify(queryPort)
                .tenantMembershipExists(
                        TENANT_ID, USER_ID
                );

        order.verify(queryPort)
                .findTenantUserRoles(
                        TENANT_ID, USER_ID
                );
    }

    @Test
    void shouldRejectUnauthorizedUserRolesQuery() {

        denyTenant();

        assertThrows(
                AccessDeniedException.class,
                () -> service.findTenantUserRoles(
                        authentication, TENANT_ID, USER_ID
                )
        );

        verifyNoInteractions(queryPort);
    }

    @Test
    void shouldRejectUserRolesWithoutMembership() {

        assertThrows(
                AccessResourceNotFoundException.class,
                () -> service.findTenantUserRoles(
                        authentication, TENANT_ID, USER_ID
                )
        );

        verify(queryPort, never())
                .findTenantUserRoles(any(), any());
    }

    @Test
    void shouldReturnEmptyUserRoles() {

        allowMembership();

        when(queryPort.findTenantUserRoles(
                TENANT_ID, USER_ID
        )).thenReturn(List.of());

        assertTrue(
                service.findTenantUserRoles(
                        authentication, TENANT_ID, USER_ID
                ).roles().isEmpty()
        );
    }

    @Test
    void shouldRejectNullUserId() {

        assertThrows(
                AccessResourceNotFoundException.class,
                () -> service.findTenantUserRoles(
                        authentication, TENANT_ID, null
                )
        );

        verifyNoInteractions(queryPort);
    }

    @Test
    void shouldReturnAssignedPermissionsAndDenyOverride() {

        allowMembership();

        var permission = tenantPermission();

        var override = new PermissionOverride(
                TENANT_PERMISSION,
                "Gerenciar papéis",
                PermissionEffect.DENY
        );

        when(queryPort.findAssignedTenantPermissions(
                TENANT_ID, USER_ID
        )).thenReturn(List.of(permission));

        when(queryPort.findTenantUserOverrides(
                TENANT_ID, USER_ID
        )).thenReturn(List.of(override));

        var result = service.findTenantUserPermissions(
                authentication, TENANT_ID, USER_ID
        );

        assertEquals(
                List.of(permission),
                result.assignedPermissions()
        );

        assertEquals(
                List.of(override),
                result.overrides()
        );

        var order = inOrder(
                authorization, queryPort
        );

        order.verify(authorization)
                .requireTenantOwner(
                        authentication, TENANT_ID
                );

        order.verify(queryPort)
                .tenantMembershipExists(
                        TENANT_ID, USER_ID
                );

        order.verify(queryPort)
                .findAssignedTenantPermissions(
                        TENANT_ID, USER_ID
                );

        order.verify(queryPort)
                .findTenantUserOverrides(
                        TENANT_ID, USER_ID
                );
    }

    @Test
    void shouldReturnAllowWithoutAssignedPermissions() {

        allowMembership();

        var override = new PermissionOverride(
                TENANT_PERMISSION,
                "Gerenciar papéis",
                PermissionEffect.ALLOW
        );

        when(queryPort.findAssignedTenantPermissions(
                TENANT_ID, USER_ID
        )).thenReturn(List.of());

        when(queryPort.findTenantUserOverrides(
                TENANT_ID, USER_ID
        )).thenReturn(List.of(override));

        var result = service.findTenantUserPermissions(
                authentication, TENANT_ID, USER_ID
        );

        assertTrue(
                result.assignedPermissions().isEmpty()
        );

        assertEquals(
                List.of(override),
                result.overrides()
        );
    }

    @Test
    void shouldRejectUnauthorizedUserPermissionQuery() {

        denyTenant();

        assertThrows(
                AccessDeniedException.class,
                () -> service.findTenantUserPermissions(
                        authentication, TENANT_ID, USER_ID
                )
        );

        verifyNoInteractions(queryPort);
    }

    @Test
    void shouldRejectUserPermissionsWithoutMembership() {

        assertThrows(
                AccessResourceNotFoundException.class,
                () -> service.findTenantUserPermissions(
                        authentication, TENANT_ID, USER_ID
                )
        );

        verify(queryPort, never())
                .findAssignedTenantPermissions(any(), any());

        verify(queryPort, never())
                .findTenantUserOverrides(any(), any());
    }

    @Test
    void shouldReturnEmptyUserPermissions() {

        allowMembership();

        when(queryPort.findAssignedTenantPermissions(
                TENANT_ID, USER_ID
        )).thenReturn(List.of());

        when(queryPort.findTenantUserOverrides(
                TENANT_ID, USER_ID
        )).thenReturn(List.of());

        var result = service.findTenantUserPermissions(
                authentication, TENANT_ID, USER_ID
        );

        assertTrue(
                result.assignedPermissions().isEmpty()
        );

        assertTrue(result.overrides().isEmpty());
    }

    @Test
    void shouldPreserveImmutableResponseCollections() {

        var permissions = new ArrayList<>(
                List.of(tenantPermission())
        );

        var roles = new ArrayList<>(
                List.of(tenantRole())
        );

        var overrides = new ArrayList<>(
                List.of(
                        new PermissionOverride(
                                TENANT_PERMISSION,
                                "Gerenciar papéis",
                                PermissionEffect.ALLOW
                        )
                )
        );

        var rolePermissions = new RolePermissions(
                TENANT_ID, ROLE_ID, permissions
        );

        var userRoles = new UserRoles(
                TENANT_ID, USER_ID, roles
        );

        var userPermissions = new UserPermissions(
                TENANT_ID,
                USER_ID,
                permissions,
                overrides
        );

        permissions.clear();
        roles.clear();
        overrides.clear();

        assertEquals(
                1, rolePermissions.permissions().size()
        );

        assertEquals(1, userRoles.roles().size());

        assertEquals(
                1, userPermissions.assignedPermissions().size()
        );

        assertEquals(
                1, userPermissions.overrides().size()
        );

        assertThrows(
                UnsupportedOperationException.class,
                () -> rolePermissions.permissions().clear()
        );

        assertThrows(
                UnsupportedOperationException.class,
                () -> userRoles.roles().clear()
        );

        assertThrows(
                UnsupportedOperationException.class,
                () -> userPermissions.assignedPermissions().clear()
        );

        assertThrows(
                UnsupportedOperationException.class,
                () -> userPermissions.overrides().clear()
        );
    }

    private void allowMembership() {

        when(queryPort.tenantMembershipExists(
                TENANT_ID, USER_ID
        )).thenReturn(true);
    }

    private void denyTenant() {

        doThrow(new AccessDeniedException("Denied"))
                .when(authorization)
                .requireTenantOwner(
                        authentication, TENANT_ID
                );
    }

    private PermissionSummary platformPermission() {

        return new PermissionSummary(
                PLATFORM_PERMISSION,
                "Gerenciar papéis globais",
                PermissionScope.PLATFORM
        );
    }

    private PermissionSummary tenantPermission() {

        return new PermissionSummary(
                TENANT_PERMISSION,
                "Gerenciar papéis",
                PermissionScope.TENANT
        );
    }

    private RoleSummary tenantRole() {

        return new RoleSummary(
                ROLE_ID,
                TENANT_ID,
                "CUSTOM_ROLE",
                "Papel personalizado",
                false,
                false
        );
    }
}
