package com.spaflow.identity.application.usecase;

import com.spaflow.identity.application.port.out.PlatformRoleRepositoryPort;
import com.spaflow.identity.application.port.out.UserRepositoryPort;
import com.spaflow.identity.domain.model.AuthenticationContext;
import com.spaflow.identity.domain.model.AuthenticationRole;
import com.spaflow.identity.domain.model.RefreshSessionFamily;
import com.spaflow.identity.domain.model.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PlatformSessionIdentityResolverTest {

    private static final Instant NOW =
            Instant.parse("2026-12-09T12:00:00Z");

    private final UUID userId = UUID.randomUUID();

    @Mock
    private UserRepositoryPort users;

    @Mock
    private PlatformRoleRepositoryPort platformRoles;

    private PlatformSessionIdentityResolver resolver;

    @BeforeEach
    void setUp() {

        resolver = new PlatformSessionIdentityResolver(
                users,
                platformRoles
        );
    }

    @Test
    void shouldResolveActivePlatformOwner() {

        User user = prepareActiveUser();

        when(user.id()).thenReturn(userId);
        when(user.email()).thenReturn("admin@example.test");
        when(user.fullName()).thenReturn("Administrador");

        when(platformRoles.findActiveRoleByUserId(userId))
                .thenReturn(Optional.of(
                        AuthenticationRole.PLATFORM_OWNER
                ));

        var result = resolver.resolve(platformFamily())
                .orElseThrow();

        assertEquals(userId, result.userId());
        assertNull(result.tenantId());

        assertEquals(
                AuthenticationContext.PLATFORM,
                result.context()
        );

        assertEquals(
                AuthenticationRole.PLATFORM_OWNER,
                result.role()
        );
    }

    @Test
    void shouldResolveCurrentRoleInsteadOfPreviousRole() {

        User user = prepareActiveUser();

        when(user.id()).thenReturn(userId);
        when(user.email()).thenReturn("admin@example.test");
        when(user.fullName()).thenReturn("Administrador");

        when(platformRoles.findActiveRoleByUserId(userId))
                .thenReturn(Optional.of(
                        AuthenticationRole.PLATFORM_AUDITOR
                ));

        var result = resolver.resolve(platformFamily())
                .orElseThrow();

        assertEquals(
                AuthenticationRole.PLATFORM_AUDITOR,
                result.role()
        );
    }

    @Test
    void shouldRejectMissingUser() {

        when(users.findById(userId))
                .thenReturn(Optional.empty());

        assertTrue(
                resolver.resolve(platformFamily()).isEmpty()
        );

        verifyNoInteractions(platformRoles);
    }

    @Test
    void shouldRejectInactiveUser() {

        User user = mock(User.class);

        when(users.findById(userId))
                .thenReturn(Optional.of(user));

        when(user.canAuthenticate()).thenReturn(false);

        assertTrue(
                resolver.resolve(platformFamily()).isEmpty()
        );

        verifyNoInteractions(platformRoles);
    }

    @Test
    void shouldRejectUnverifiedUser() {

        User user = mock(User.class);

        when(users.findById(userId))
                .thenReturn(Optional.of(user));

        when(user.canAuthenticate()).thenReturn(true);

        when(user.emailVerifiedAt()).thenReturn(null);

        assertTrue(
                resolver.resolve(platformFamily()).isEmpty()
        );

        verifyNoInteractions(platformRoles);
    }

    @Test
    void shouldRejectRemovedPlatformMembership() {

        User user = prepareActiveUser();

        when(user.id()).thenReturn(userId);

        when(platformRoles.findActiveRoleByUserId(userId))
                .thenReturn(Optional.empty());

        assertTrue(
                resolver.resolve(platformFamily()).isEmpty()
        );
    }

    @Test
    void shouldRejectTenantRole() {

        User user = prepareActiveUser();

        when(user.id()).thenReturn(userId);

        when(platformRoles.findActiveRoleByUserId(userId))
                .thenReturn(Optional.of(
                        AuthenticationRole.TENANT_OWNER
                ));

        assertTrue(
                resolver.resolve(platformFamily()).isEmpty()
        );
    }

    @Test
    void shouldRejectCustomerRole() {

        User user = prepareActiveUser();

        when(user.id()).thenReturn(userId);

        when(platformRoles.findActiveRoleByUserId(userId))
                .thenReturn(Optional.of(
                        AuthenticationRole.CUSTOMER
                ));

        assertTrue(
                resolver.resolve(platformFamily()).isEmpty()
        );
    }

    @Test
    void shouldRejectCustomerFamily() {

        var family = RefreshSessionFamily.create(
                userId,
                null,
                AuthenticationContext.CUSTOMER,
                NOW
        );

        assertTrue(resolver.resolve(family).isEmpty());

        verifyNoInteractions(users, platformRoles);
    }

    @Test
    void shouldRejectTenantFamily() {

        var family = RefreshSessionFamily.create(
                userId,
                UUID.randomUUID(),
                AuthenticationContext.TENANT,
                NOW
        );

        assertTrue(resolver.resolve(family).isEmpty());

        verifyNoInteractions(users, platformRoles);
    }

    @Test
    void shouldRejectRevokedPlatformFamily() {

        var family = platformFamily()
                .revoke(NOW.plusSeconds(60), "LOGOUT");

        assertTrue(resolver.resolve(family).isEmpty());

        verifyNoInteractions(users, platformRoles);
    }

    @Test
    void shouldRejectNullFamily() {

        assertTrue(resolver.resolve(null).isEmpty());

        verifyNoInteractions(users, platformRoles);
    }

    private RefreshSessionFamily platformFamily() {

        return RefreshSessionFamily.create(
                userId,
                null,
                AuthenticationContext.PLATFORM,
                NOW
        );
    }

    private User prepareActiveUser() {

        User user = mock(User.class);

        when(users.findById(userId))
                .thenReturn(Optional.of(user));

        when(user.canAuthenticate()).thenReturn(true);
        when(user.emailVerifiedAt()).thenReturn(NOW);

        return user;
    }
}
