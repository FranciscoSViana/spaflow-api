package com.spaflow.shared.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.Authentication;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TenantPermissionGuardHardeningTest {

    private static final String PERMISSION =
            "tenant.bookings.read";

    private CurrentTenantProvider currentTenant;

    private PermissionAuthorizationService authorization;

    private Authentication authentication;

    private TenantPermissionGuard guard;

    @BeforeEach
    void setUp() {

        currentTenant =
                mock(CurrentTenantProvider.class);

        authorization =
                mock(PermissionAuthorizationService.class);

        authentication =
                mock(Authentication.class);

        guard = new TenantPermissionGuard(
                currentTenant,
                authorization
        );
    }

    @Test
    void shouldDelegateAuthorizationUsingCurrentTenant() {

        UUID tenantId = UUID.randomUUID();

        when(currentTenant.requireTenantId())
                .thenReturn(tenantId);

        when(
                authorization.can(
                        authentication,
                        PERMISSION,
                        tenantId
                )
        ).thenReturn(true);

        assertTrue(
                guard.can(
                        authentication,
                        PERMISSION
                )
        );

        verify(currentTenant)
                .requireTenantId();

        verify(authorization)
                .can(
                        authentication,
                        PERMISSION,
                        tenantId
                );
    }

    @Test
    void shouldPreserveAuthorizationDenial() {

        UUID tenantId = UUID.randomUUID();

        when(currentTenant.requireTenantId())
                .thenReturn(tenantId);

        when(
                authorization.can(
                        authentication,
                        PERMISSION,
                        tenantId
                )
        ).thenReturn(false);

        assertFalse(
                guard.can(
                        authentication,
                        PERMISSION
                )
        );

        verify(authorization)
                .can(
                        authentication,
                        PERMISSION,
                        tenantId
                );
    }

    @Test
    void shouldNotAuthorizeWhenTenantContextIsUnavailable() {

        when(currentTenant.requireTenantId())
                .thenThrow(
                        new AuthenticationCredentialsNotFoundException(
                                "Tenant indisponivel."
                        )
                );

        assertThrows(
                AuthenticationCredentialsNotFoundException.class,
                () -> guard.can(
                        authentication,
                        PERMISSION
                )
        );

        verifyNoInteractions(authorization);
    }

    @Test
    void shouldDelegateExplicitTenantWithoutReplacingIt() {

        UUID targetTenant = UUID.randomUUID();

        when(
                authorization.can(
                        authentication,
                        PERMISSION,
                        targetTenant
                )
        ).thenReturn(true);

        assertTrue(
                guard.canForTenant(
                        authentication,
                        PERMISSION,
                        targetTenant
                )
        );

        verify(authorization)
                .can(
                        authentication,
                        PERMISSION,
                        targetTenant
                );

        verifyNoInteractions(currentTenant);
    }

    @Test
    void shouldPreserveExplicitTenantAuthorizationDenial() {

        UUID targetTenant = UUID.randomUUID();

        when(
                authorization.can(
                        authentication,
                        PERMISSION,
                        targetTenant
                )
        ).thenReturn(false);

        assertFalse(
                guard.canForTenant(
                        authentication,
                        PERMISSION,
                        targetTenant
                )
        );

        verify(authorization)
                .can(
                        authentication,
                        PERMISSION,
                        targetTenant
                );

        verifyNoInteractions(currentTenant);
    }

    @Test
    void shouldNotReplaceNullExplicitTenantWithCurrentTenant() {

        when(
                authorization.can(
                        authentication,
                        PERMISSION,
                        null
                )
        ).thenReturn(false);

        assertFalse(
                guard.canForTenant(
                        authentication,
                        PERMISSION,
                        null
                )
        );

        verify(authorization)
                .can(
                        authentication,
                        PERMISSION,
                        null
                );

        verifyNoInteractions(currentTenant);
    }
}
