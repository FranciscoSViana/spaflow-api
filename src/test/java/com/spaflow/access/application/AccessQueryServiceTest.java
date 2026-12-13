package com.spaflow.access.application;

import com.spaflow.access.application.port.out.AccessQueryAuthorizationPort;
import com.spaflow.access.application.port.out.AccessQueryPort;
import com.spaflow.access.domain.model.AccessQueryModels.PermissionScope;
import com.spaflow.access.domain.model.AccessQueryModels.UserPage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AccessQueryServiceTest {

    private static final UUID TENANT_ID =
            UUID.randomUUID();

    private AccessQueryPort queryPort;

    private AccessQueryAuthorizationPort authorization;

    private Authentication authentication;

    private AccessQueryService service;

    @BeforeEach
    void setUp() {

        queryPort = mock(AccessQueryPort.class);

        authorization = mock(
                AccessQueryAuthorizationPort.class
        );

        authentication = mock(Authentication.class);

        service = new AccessQueryService(
                queryPort,
                authorization
        );
    }

    @Test
    void shouldRejectUnauthorizedPlatformUserQuery() {

        doThrow(new AccessDeniedException("Denied"))
                .when(authorization)
                .requirePlatformOwner(
                        authentication,
                        "platform.users.manage"
                );

        assertThrows(
                AccessDeniedException.class,
                () -> service.findPlatformUsers(
                        authentication, 0, 20
                )
        );

        verifyNoInteractions(queryPort);
    }

    @Test
    void shouldRejectUnauthorizedTenantUserQuery() {

        denyTenant();

        assertThrows(
                AccessDeniedException.class,
                () -> service.findTenantUsers(
                        authentication, TENANT_ID, 0, 20
                )
        );

        verifyNoInteractions(queryPort);
    }

    @Test
    void shouldRejectUnauthorizedPlatformRoleQuery() {

        denyPlatformRoles();

        assertThrows(
                AccessDeniedException.class,
                () -> service.findPlatformRoles(
                        authentication
                )
        );

        verifyNoInteractions(queryPort);
    }

    @Test
    void shouldRejectUnauthorizedTenantRoleQuery() {

        denyTenant();

        assertThrows(
                AccessDeniedException.class,
                () -> service.findTenantRoles(
                        authentication, TENANT_ID
                )
        );

        verifyNoInteractions(queryPort);
    }

    @Test
    void shouldRejectUnauthorizedPlatformPermissionQuery() {

        denyPlatformRoles();

        assertThrows(
                AccessDeniedException.class,
                () -> service.findPlatformPermissions(
                        authentication
                )
        );

        verifyNoInteractions(queryPort);
    }

    @Test
    void shouldRejectUnauthorizedTenantPermissionQuery() {

        denyTenant();

        assertThrows(
                AccessDeniedException.class,
                () -> service.findTenantPermissions(
                        authentication, TENANT_ID
                )
        );

        verifyNoInteractions(queryPort);
    }

    @Test
    void shouldAuthorizeBeforeQueryingPlatformUsers() {

        var page = UserPage.of(
                List.of(), 0, 20, 0
        );

        when(queryPort.findPlatformUsers(0, 20))
                .thenReturn(page);

        assertSame(
                page,
                service.findPlatformUsers(
                        authentication, 0, 20
                )
        );

        var order = inOrder(
                authorization, queryPort
        );

        order.verify(authorization)
                .requirePlatformOwner(
                        authentication,
                        "platform.users.manage"
                );

        order.verify(queryPort)
                .findPlatformUsers(0, 20);
    }

    @Test
    void shouldAuthorizeBeforeQueryingTenantUsers() {

        var page = UserPage.of(
                List.of(), 0, 20, 0
        );

        when(queryPort.findTenantUsers(
                TENANT_ID, 0, 20
        )).thenReturn(page);

        assertSame(
                page,
                service.findTenantUsers(
                        authentication, TENANT_ID, 0, 20
                )
        );

        var order = inOrder(
                authorization, queryPort
        );

        order.verify(authorization)
                .requireTenantOwner(
                        authentication, TENANT_ID
                );

        order.verify(queryPort)
                .findTenantUsers(
                        TENANT_ID, 0, 20
                );
    }

    @Test
    void shouldAuthorizeBeforeQueryingPlatformRoles() {

        when(queryPort.findPlatformRoles())
                .thenReturn(List.of());

        assertTrue(
                service.findPlatformRoles(
                        authentication
                ).isEmpty()
        );

        var order = inOrder(
                authorization, queryPort
        );

        order.verify(authorization)
                .requirePlatformOwner(
                        authentication,
                        "platform.roles.manage"
                );

        order.verify(queryPort)
                .findPlatformRoles();
    }

    @Test
    void shouldAuthorizeBeforeQueryingTenantRoles() {

        when(queryPort.findTenantRoles(TENANT_ID))
                .thenReturn(List.of());

        assertTrue(
                service.findTenantRoles(
                        authentication, TENANT_ID
                ).isEmpty()
        );

        var order = inOrder(
                authorization, queryPort
        );

        order.verify(authorization)
                .requireTenantOwner(
                        authentication, TENANT_ID
                );

        order.verify(queryPort)
                .findTenantRoles(TENANT_ID);
    }

    @Test
    void shouldQueryOnlyPlatformPermissions() {

        when(queryPort.findPermissions(
                PermissionScope.PLATFORM
        )).thenReturn(List.of());

        service.findPlatformPermissions(authentication);

        var order = inOrder(
                authorization, queryPort
        );

        order.verify(authorization)
                .requirePlatformOwner(
                        authentication,
                        "platform.roles.manage"
                );

        order.verify(queryPort)
                .findPermissions(
                        PermissionScope.PLATFORM
                );
    }

    @Test
    void shouldQueryOnlyTenantPermissions() {

        when(queryPort.findPermissions(
                PermissionScope.TENANT
        )).thenReturn(List.of());

        service.findTenantPermissions(
                authentication, TENANT_ID
        );

        var order = inOrder(
                authorization, queryPort
        );

        order.verify(authorization)
                .requireTenantOwner(
                        authentication, TENANT_ID
                );

        order.verify(queryPort)
                .findPermissions(
                        PermissionScope.TENANT
                );
    }

    @ParameterizedTest
    @CsvSource({
            "-1,20",
            "0,0",
            "0,101",
            "0,-1"
    })
    void shouldRejectInvalidPlatformPagination(
            int page,
            int size
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> service.findPlatformUsers(
                        authentication, page, size
                )
        );

        verifyNoInteractions(queryPort);
    }

    @ParameterizedTest
    @CsvSource({
            "-1,20",
            "0,0",
            "0,101",
            "0,-1"
    })
    void shouldRejectInvalidTenantPagination(
            int page,
            int size
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> service.findTenantUsers(
                        authentication,
                        TENANT_ID,
                        page,
                        size
                )
        );

        verifyNoInteractions(queryPort);
    }

    @ParameterizedTest
    @CsvSource({
            "0,20,0",
            "1,20,1",
            "20,20,1",
            "21,20,2",
            "100,20,5",
            "101,20,6",
            "1000,100,10",
            "1001,100,11"
    })
    void shouldCalculateTotalPages(
            long totalElements,
            int size,
            long expectedPages
    ) {

        var page = UserPage.of(
                List.of(),
                0,
                size,
                totalElements
        );

        assertEquals(
                expectedPages,
                page.totalPages()
        );

        assertEquals(
                totalElements,
                page.totalElements()
        );

        assertEquals(size, page.size());
    }

    @Test
    void shouldPreservePermissionScopes() {

        assertEquals(
                PermissionScope.PLATFORM,
                PermissionScope.valueOf("PLATFORM")
        );

        assertEquals(
                PermissionScope.TENANT,
                PermissionScope.valueOf("TENANT")
        );
    }

    private void denyTenant() {

        doThrow(new AccessDeniedException("Denied"))
                .when(authorization)
                .requireTenantOwner(
                        authentication,
                        TENANT_ID
                );
    }

    private void denyPlatformRoles() {

        doThrow(new AccessDeniedException("Denied"))
                .when(authorization)
                .requirePlatformOwner(
                        authentication,
                        "platform.roles.manage"
                );
    }
}
