package com.spaflow.identity.application.usecase;

import com.spaflow.identity.application.exception.InvalidCredentialsException;
import com.spaflow.identity.application.port.out.PlatformRoleRepositoryPort;
import com.spaflow.identity.domain.model.AuthenticationContext;
import com.spaflow.identity.domain.model.AuthenticationRole;
import com.spaflow.identity.domain.model.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PlatformLoginApplicationServiceTest {

    @Mock
    private GlobalCredentialAuthenticationService credentials;

    @Mock
    private PlatformRoleRepositoryPort platformRoles;

    private PlatformLoginApplicationService service;

    private final UUID userId = UUID.randomUUID();

    private final String email = "admin@example.test";
    private final String password = "SenhaTeste@2026";

    @BeforeEach
    void setUp() {

        service = new PlatformLoginApplicationService(
                credentials,
                platformRoles
        );
    }

    @Test
    void shouldAuthenticatePlatformOwnerWithoutTenant() {

        User user = mock(User.class);

        when(user.id()).thenReturn(userId);
        when(user.email()).thenReturn(email);
        when(user.fullName()).thenReturn("Admin Global");

        when(credentials.authenticate(email, password))
                .thenReturn(user);

        when(platformRoles.findActiveRoleByUserId(userId))
                .thenReturn(
                        Optional.of(
                                AuthenticationRole.PLATFORM_OWNER
                        )
                );

        var result = service.login(email, password);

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
    void shouldRejectUserWithoutPlatformMembership() {

        User user = mock(User.class);

        when(user.id()).thenReturn(userId);

        when(credentials.authenticate(email, password))
                .thenReturn(user);

        when(platformRoles.findActiveRoleByUserId(userId))
                .thenReturn(Optional.empty());

        assertThrows(
                InvalidCredentialsException.class,
                () -> service.login(email, password)
        );
    }

    @Test
    void shouldRejectTenantRole() {

        User user = mock(User.class);

        when(user.id()).thenReturn(userId);

        when(credentials.authenticate(email, password))
                .thenReturn(user);

        when(platformRoles.findActiveRoleByUserId(userId))
                .thenReturn(
                        Optional.of(
                                AuthenticationRole.TENANT_OWNER
                        )
                );

        assertThrows(
                InvalidCredentialsException.class,
                () -> service.login(email, password)
        );
    }

    @Test
    void shouldRejectCustomerRole() {

        User user = mock(User.class);

        when(user.id()).thenReturn(userId);

        when(credentials.authenticate(email, password))
                .thenReturn(user);

        when(platformRoles.findActiveRoleByUserId(userId))
                .thenReturn(
                        Optional.of(
                                AuthenticationRole.CUSTOMER
                        )
                );

        assertThrows(
                InvalidCredentialsException.class,
                () -> service.login(email, password)
        );
    }

    @Test
    void shouldRejectInvalidCredentialsBeforeCheckingRoles() {

        when(credentials.authenticate(email, password))
                .thenThrow(
                        new InvalidCredentialsException()
                );

        assertThrows(
                InvalidCredentialsException.class,
                () -> service.login(email, password)
        );

        verifyNoInteractions(platformRoles);
    }
}
