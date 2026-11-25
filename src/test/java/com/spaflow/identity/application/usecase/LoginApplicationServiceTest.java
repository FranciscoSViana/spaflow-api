package com.spaflow.identity.application.usecase;

import com.spaflow.identity.application.exception.InvalidCredentialsException;
import com.spaflow.identity.application.port.in.AuthenticatedIdentity;
import com.spaflow.identity.application.port.in.LoginCommand;
import com.spaflow.identity.application.port.out.PasswordHasherPort;
import com.spaflow.identity.application.port.out.TenantMembershipRepositoryPort;
import com.spaflow.identity.application.port.out.UserRepositoryPort;
import com.spaflow.identity.domain.model.TenantMembership;
import com.spaflow.identity.domain.model.TenantRole;
import com.spaflow.identity.domain.model.User;
import com.spaflow.identity.domain.model.UserStatus;
import com.spaflow.tenant.application.port.out.TenantRepositoryPort;
import com.spaflow.tenant.domain.model.Tenant;
import com.spaflow.tenant.domain.model.TenantStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LoginApplicationServiceTest {

    @Mock
    private UserRepositoryPort userRepository;

    @Mock
    private TenantMembershipRepositoryPort membershipRepository;

    @Mock
    private TenantRepositoryPort tenantRepository;

    @Mock
    private PasswordHasherPort passwordHasher;

    private LoginApplicationService service;

    private UUID tenantId;
    private User user;
    private TenantMembership membership;

    @BeforeEach
    void setUp() {
        service = new LoginApplicationService(
                userRepository,
                membershipRepository,
                tenantRepository,
                passwordHasher
        );

        tenantId = UUID.randomUUID();

        Instant now = Instant.now();

        user = new User(
                UUID.randomUUID(),
                "ana@spaflow.com.br",
                "argon2-hash",
                "Ana Silva",
                UserStatus.ACTIVE,
                now,
                now,
                now
        );

        membership = TenantMembership.create(
                tenantId,
                user.id(),
                TenantRole.TENANT_ADMIN
        );
    }

    private LoginCommand validCommand() {
        return new LoginCommand(
                "ana@spaflow.com.br",
                "SenhaSegura@2026",
                tenantId
        );
    }

    @Test
    void shouldRejectUnknownEmail() {
        when(userRepository.findByEmail(user.email()))
                .thenReturn(Optional.empty());

        assertThrows(
                InvalidCredentialsException.class,
                () -> service.login(validCommand())
        );
    }

    @Test
    void shouldRejectWrongPassword() {
        when(userRepository.findByEmail(user.email()))
                .thenReturn(Optional.of(user));

        when(passwordHasher.matches(
                "SenhaSegura@2026",
                user.passwordHash()
        )).thenReturn(false);

        assertThrows(
                InvalidCredentialsException.class,
                () -> service.login(validCommand())
        );
    }

    @Test
    void shouldRejectBlockedUser() {
        Instant now = Instant.now();

        User blockedUser = new User(
                user.id(),
                user.email(),
                user.passwordHash(),
                user.fullName(),
                UserStatus.BLOCKED,
                now,
                now,
                now
        );

        when(userRepository.findByEmail(user.email()))
                .thenReturn(Optional.of(blockedUser));

        when(passwordHasher.matches(
                "SenhaSegura@2026",
                blockedUser.passwordHash()
        )).thenReturn(true);

        assertThrows(
                InvalidCredentialsException.class,
                () -> service.login(validCommand())
        );
    }

    @Test
    void shouldRejectUnverifiedEmail() {
        User unverifiedUser = new User(
                user.id(),
                user.email(),
                user.passwordHash(),
                user.fullName(),
                UserStatus.ACTIVE,
                null,
                user.createdAt(),
                user.updatedAt()
        );

        when(userRepository.findByEmail(user.email()))
                .thenReturn(Optional.of(unverifiedUser));

        when(passwordHasher.matches(
                "SenhaSegura@2026",
                unverifiedUser.passwordHash()
        )).thenReturn(true);

        assertThrows(
                InvalidCredentialsException.class,
                () -> service.login(validCommand())
        );
    }

    @Test
    void shouldRejectMissingTenant() {
        when(userRepository.findByEmail(user.email()))
                .thenReturn(Optional.of(user));

        when(passwordHasher.matches(
                "SenhaSegura@2026",
                user.passwordHash()
        )).thenReturn(true);

        when(tenantRepository.findById(tenantId))
                .thenReturn(Optional.empty());

        assertThrows(
                InvalidCredentialsException.class,
                () -> service.login(validCommand())
        );
    }

    @Test
    void shouldRejectMissingMembership() {
        when(userRepository.findByEmail(user.email()))
                .thenReturn(Optional.of(user));

        when(passwordHasher.matches(
                "SenhaSegura@2026",
                user.passwordHash()
        )).thenReturn(true);

        Tenant activeTenant = mock(Tenant.class);

        when(activeTenant.getStatus()).thenReturn(TenantStatus.ACTIVE);

        when(tenantRepository.findById(tenantId))
                .thenReturn(Optional.of(activeTenant));

        when(membershipRepository.findByTenantIdAndUserId(
                tenantId,
                user.id()
        )).thenReturn(Optional.empty());

        assertThrows(
                InvalidCredentialsException.class,
                () -> service.login(validCommand())
        );
    }

    @Test
    void shouldAuthenticateValidUser() {
        when(userRepository.findByEmail(user.email()))
                .thenReturn(Optional.of(user));

        when(passwordHasher.matches(
                "SenhaSegura@2026",
                user.passwordHash()
        )).thenReturn(true);

        Tenant activeTenant = mock(Tenant.class);

        when(activeTenant.getStatus()).thenReturn(TenantStatus.ACTIVE);

        when(tenantRepository.findById(tenantId))
                .thenReturn(Optional.of(activeTenant));

        when(membershipRepository.findByTenantIdAndUserId(
                tenantId,
                user.id()
        )).thenReturn(Optional.of(membership));

        AuthenticatedIdentity result =
                service.login(validCommand());

        assertEquals(user.id(), result.userId());
        assertEquals(tenantId, result.tenantId());
        assertEquals(TenantRole.TENANT_ADMIN, result.role());
        assertEquals(user.email(), result.email());
    }
}
