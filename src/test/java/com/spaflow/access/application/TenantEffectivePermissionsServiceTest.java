package com.spaflow.access.application;

import com.spaflow.access.application.port.out.TenantPermissionCatalogPort;
import com.spaflow.access.application.service.TenantEffectivePermissionsService;
import com.spaflow.access.domain.model.TenantEffectivePermissions;
import com.spaflow.shared.security.PermissionAuthorizationService;
import com.spaflow.shared.security.TenantAuthorizationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TenantEffectivePermissionsServiceTest {

    private static final UUID USER_ID =
            UUID.fromString(
                    "10000000-0000-0000-0000-000000000001"
            );

    private static final UUID TENANT_ID =
            UUID.fromString(
                    "20000000-0000-0000-0000-000000000001"
            );

    private static final String SERVICE_READ =
            "tenant.services.read";

    private static final String SERVICE_MANAGE =
            "tenant.services.manage";

    private static final String PROFESSIONAL_READ =
            "tenant.professionals.read";

    private TenantAuthorizationService tenantAuthorization;

    private PermissionAuthorizationService permissionAuthorization;

    private TenantPermissionCatalogPort permissionCatalog;

    private TenantEffectivePermissionsService service;

    @BeforeEach
    void setUp() {

        tenantAuthorization =
                mock(TenantAuthorizationService.class);

        permissionAuthorization =
                mock(PermissionAuthorizationService.class);

        permissionCatalog =
                mock(TenantPermissionCatalogPort.class);

        service = new TenantEffectivePermissionsService(
                tenantAuthorization,
                permissionAuthorization,
                permissionCatalog
        );
    }

    @Test
    void shouldRejectMissingAuthentication() {

        assertThrows(
                AccessDeniedException.class,
                () -> service.execute(null)
        );

        verifyNoInteractions(
                tenantAuthorization,
                permissionAuthorization,
                permissionCatalog
        );
    }

    @Test
    void shouldRejectUnauthenticatedToken() {

        JwtAuthenticationToken authentication =
                authentication(
                        "TENANT",
                        USER_ID.toString(),
                        TENANT_ID.toString()
                );

        authentication.setAuthenticated(false);

        assertThrows(
                AccessDeniedException.class,
                () -> service.execute(authentication)
        );

        verifyNoInteractions(
                tenantAuthorization,
                permissionAuthorization,
                permissionCatalog
        );
    }

    @Test
    void shouldRejectPlatformContext() {

        JwtAuthenticationToken authentication =
                authentication(
                        "PLATFORM",
                        USER_ID.toString(),
                        TENANT_ID.toString()
                );

        assertThrows(
                AccessDeniedException.class,
                () -> service.execute(authentication)
        );

        verifyNoInteractions(
                tenantAuthorization,
                permissionAuthorization,
                permissionCatalog
        );
    }

    @Test
    void shouldRejectCustomerContext() {

        JwtAuthenticationToken authentication =
                authentication(
                        "CUSTOMER",
                        USER_ID.toString(),
                        TENANT_ID.toString()
                );

        assertThrows(
                AccessDeniedException.class,
                () -> service.execute(authentication)
        );

        verifyNoInteractions(
                tenantAuthorization,
                permissionAuthorization,
                permissionCatalog
        );
    }

    @Test
    void shouldRejectInvalidUserIdentifier() {

        JwtAuthenticationToken authentication =
                authentication(
                        "TENANT",
                        "invalid-user",
                        TENANT_ID.toString()
                );

        assertThrows(
                AccessDeniedException.class,
                () -> service.execute(authentication)
        );

        verifyNoInteractions(
                tenantAuthorization,
                permissionAuthorization,
                permissionCatalog
        );
    }

    @Test
    void shouldRejectInvalidTenantIdentifier() {

        JwtAuthenticationToken authentication =
                authentication(
                        "TENANT",
                        USER_ID.toString(),
                        "invalid-tenant"
                );

        assertThrows(
                AccessDeniedException.class,
                () -> service.execute(authentication)
        );

        verifyNoInteractions(
                tenantAuthorization,
                permissionAuthorization,
                permissionCatalog
        );
    }

    @Test
    void shouldRejectMissingTenantIdentifier() {

        JwtAuthenticationToken authentication =
                authentication(
                        "TENANT",
                        USER_ID.toString(),
                        null
                );

        assertThrows(
                AccessDeniedException.class,
                () -> service.execute(authentication)
        );

        verifyNoInteractions(
                tenantAuthorization,
                permissionAuthorization,
                permissionCatalog
        );
    }

    @Test
    void shouldRejectZeroTenantIdentifier() {

        JwtAuthenticationToken authentication =
                authentication(
                        "TENANT",
                        USER_ID.toString(),
                        new UUID(0L, 0L).toString()
                );

        assertThrows(
                AccessDeniedException.class,
                () -> service.execute(authentication)
        );

        verifyNoInteractions(
                tenantAuthorization,
                permissionAuthorization,
                permissionCatalog
        );
    }

    @Test
    void shouldRejectIneligibleTenantSession() {

        JwtAuthenticationToken authentication =
                tenantAuthentication();

        when(tenantAuthorization.canAccess(authentication))
                .thenReturn(false);

        assertThrows(
                AccessDeniedException.class,
                () -> service.execute(authentication)
        );

        verify(tenantAuthorization)
                .canAccess(authentication);

        verifyNoInteractions(
                permissionAuthorization,
                permissionCatalog
        );
    }

    @Test
    void shouldReturnOnlyEffectivelyAuthorizedPermissions() {

        JwtAuthenticationToken authentication =
                tenantAuthentication();

        allowTenantSession(authentication);

        when(permissionCatalog.findTenantPermissionCodes())
                .thenReturn(
                        List.of(
                                SERVICE_READ,
                                SERVICE_MANAGE,
                                PROFESSIONAL_READ
                        )
                );

        when(permissionAuthorization.can(
                authentication,
                SERVICE_READ,
                TENANT_ID
        )).thenReturn(true);

        when(permissionAuthorization.can(
                authentication,
                PROFESSIONAL_READ,
                TENANT_ID
        )).thenReturn(true);

        TenantEffectivePermissions result =
                service.execute(authentication);

        assertEquals(USER_ID, result.userId());

        assertEquals(TENANT_ID, result.tenantId());

        assertEquals(
                List.of(
                        PROFESSIONAL_READ,
                        SERVICE_READ
                ),
                result.permissions()
        );

        verify(permissionAuthorization).can(
                authentication,
                SERVICE_MANAGE,
                TENANT_ID
        );
    }

    @Test
    void shouldReturnEmptyPermissionsForEligibleUserWithoutGrants() {

        JwtAuthenticationToken authentication =
                tenantAuthentication();

        allowTenantSession(authentication);

        when(permissionCatalog.findTenantPermissionCodes())
                .thenReturn(
                        List.of(
                                SERVICE_READ,
                                SERVICE_MANAGE
                        )
                );

        TenantEffectivePermissions result =
                service.execute(authentication);

        assertTrue(result.permissions().isEmpty());

        assertEquals(USER_ID, result.userId());

        assertEquals(TENANT_ID, result.tenantId());
    }

    @Test
    void shouldReturnEmptyPermissionsForEmptyCatalog() {

        JwtAuthenticationToken authentication =
                tenantAuthentication();

        allowTenantSession(authentication);

        when(permissionCatalog.findTenantPermissionCodes())
                .thenReturn(List.of());

        TenantEffectivePermissions result =
                service.execute(authentication);

        assertTrue(result.permissions().isEmpty());

        verifyNoInteractions(permissionAuthorization);
    }

    @Test
    void shouldEvaluateDuplicatePermissionOnlyOnce() {

        JwtAuthenticationToken authentication =
                tenantAuthentication();

        allowTenantSession(authentication);

        when(permissionCatalog.findTenantPermissionCodes())
                .thenReturn(
                        List.of(
                                SERVICE_READ,
                                SERVICE_READ
                        )
                );

        when(permissionAuthorization.can(
                authentication,
                SERVICE_READ,
                TENANT_ID
        )).thenReturn(true);

        TenantEffectivePermissions result =
                service.execute(authentication);

        assertEquals(
                List.of(SERVICE_READ),
                result.permissions()
        );

        verify(
                permissionAuthorization,
                times(1)
        ).can(
                authentication,
                SERVICE_READ,
                TENANT_ID
        );
    }

    @Test
    void shouldReturnImmutablePermissions() {

        JwtAuthenticationToken authentication =
                tenantAuthentication();

        allowTenantSession(authentication);

        when(permissionCatalog.findTenantPermissionCodes())
                .thenReturn(
                        List.of(SERVICE_READ)
                );

        when(permissionAuthorization.can(
                authentication,
                SERVICE_READ,
                TENANT_ID
        )).thenReturn(true);

        TenantEffectivePermissions result =
                service.execute(authentication);

        assertThrows(
                UnsupportedOperationException.class,
                () -> result.permissions().add(SERVICE_MANAGE)
        );
    }

    @Test
    void shouldReflectPermissionRevocationOnNextRequest() {

        JwtAuthenticationToken authentication =
                tenantAuthentication();

        allowTenantSession(authentication);

        when(permissionCatalog.findTenantPermissionCodes())
                .thenReturn(
                        List.of(SERVICE_READ)
                );

        when(permissionAuthorization.can(
                authentication,
                SERVICE_READ,
                TENANT_ID
        )).thenReturn(true, false);

        TenantEffectivePermissions first =
                service.execute(authentication);

        TenantEffectivePermissions second =
                service.execute(authentication);

        assertEquals(
                List.of(SERVICE_READ),
                first.permissions()
        );

        assertTrue(second.permissions().isEmpty());

        verify(
                permissionCatalog,
                times(2)
        ).findTenantPermissionCodes();
    }

    @Test
    void shouldRejectSessionRevokedBetweenRequests() {

        JwtAuthenticationToken authentication =
                tenantAuthentication();

        when(tenantAuthorization.canAccess(authentication))
                .thenReturn(true, false);

        when(permissionCatalog.findTenantPermissionCodes())
                .thenReturn(List.of());

        assertNotNull(
                service.execute(authentication)
        );

        assertThrows(
                AccessDeniedException.class,
                () -> service.execute(authentication)
        );

        verify(permissionCatalog)
                .findTenantPermissionCodes();
    }

    @Test
    void shouldNotReusePermissionsAcrossTenants() {

        UUID secondTenantId =
                UUID.fromString(
                        "20000000-0000-0000-0000-000000000002"
                );

        JwtAuthenticationToken firstAuthentication =
                tenantAuthentication();

        JwtAuthenticationToken secondAuthentication =
                authentication(
                        "TENANT",
                        USER_ID.toString(),
                        secondTenantId.toString()
                );

        allowTenantSession(firstAuthentication);

        allowTenantSession(secondAuthentication);

        when(permissionCatalog.findTenantPermissionCodes())
                .thenReturn(
                        List.of(SERVICE_READ)
                );

        when(permissionAuthorization.can(
                firstAuthentication,
                SERVICE_READ,
                TENANT_ID
        )).thenReturn(true);

        when(permissionAuthorization.can(
                secondAuthentication,
                SERVICE_READ,
                secondTenantId
        )).thenReturn(false);

        TenantEffectivePermissions first =
                service.execute(firstAuthentication);

        TenantEffectivePermissions second =
                service.execute(secondAuthentication);

        assertEquals(TENANT_ID, first.tenantId());

        assertEquals(secondTenantId, second.tenantId());

        assertEquals(
                List.of(SERVICE_READ),
                first.permissions()
        );

        assertTrue(second.permissions().isEmpty());
    }

    @Test
    void shouldPropagateAuthorizationFailureInsteadOfGrantingAccess() {

        JwtAuthenticationToken authentication =
                tenantAuthentication();

        allowTenantSession(authentication);

        when(permissionCatalog.findTenantPermissionCodes())
                .thenReturn(
                        List.of(SERVICE_READ)
                );

        when(permissionAuthorization.can(
                authentication,
                SERVICE_READ,
                TENANT_ID
        )).thenThrow(
                new IllegalStateException(
                        "Authorization unavailable"
                )
        );

        assertThrows(
                IllegalStateException.class,
                () -> service.execute(authentication)
        );
    }

    @Test
    void shouldDefensivelyCopyDomainPermissions() {

        List<String> source =
                new ArrayList<>(
                        List.of(
                                SERVICE_READ,
                                SERVICE_MANAGE
                        )
                );

        TenantEffectivePermissions result =
                new TenantEffectivePermissions(
                        USER_ID,
                        TENANT_ID,
                        source
                );

        source.clear();

        assertEquals(
                List.of(
                        SERVICE_MANAGE,
                        SERVICE_READ
                ),
                result.permissions()
        );
    }

    private void allowTenantSession(
            JwtAuthenticationToken authentication
    ) {

        when(tenantAuthorization.canAccess(authentication))
                .thenReturn(true);
    }

    private JwtAuthenticationToken tenantAuthentication() {

        return authentication(
                "TENANT",
                USER_ID.toString(),
                TENANT_ID.toString()
        );
    }

    private JwtAuthenticationToken authentication(
            String context,
            String subject,
            String tenantId
    ) {

        Instant now = Instant.now();

        Jwt.Builder builder = Jwt.withTokenValue("test-token")
                .header("alg", "RS256")
                .subject(subject)
                .issuedAt(now)
                .expiresAt(now.plusSeconds(300))
                .claim("context", context)
                .claim(
                        "role",
                        switch (context) {
                            case "PLATFORM" -> "PLATFORM_OWNER";
                            case "CUSTOMER" -> "CUSTOMER";
                            default -> "TENANT_OWNER";
                        }
                );

        if (tenantId != null) {

            builder.claim("tenant_id", tenantId);
        }

        return new JwtAuthenticationToken(
                builder.build(),
                List.of()
        );
    }
}
