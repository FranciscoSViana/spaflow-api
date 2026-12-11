package com.spaflow.identity.application.usecase;

import com.spaflow.identity.application.port.out.CustomerAccountRepositoryPort;
import com.spaflow.identity.application.port.out.UserRepositoryPort;
import com.spaflow.identity.domain.model.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CustomerSessionIdentityResolverTest {

    private static final Instant NOW =
            Instant.parse("2026-12-10T12:00:00Z");

    private UserRepositoryPort users;

    private CustomerAccountRepositoryPort accounts;

    private CustomerSessionIdentityResolver resolver;

    private UUID userId;

    @BeforeEach
    void setUp() {

        users = mock(UserRepositoryPort.class);

        accounts =
                mock(CustomerAccountRepositoryPort.class);

        resolver = new CustomerSessionIdentityResolver(
                users,
                accounts
        );

        userId = UUID.randomUUID();
    }

    @Test
    void shouldResolveActiveCustomerIdentity() {

        when(users.findById(userId))
                .thenReturn(
                        Optional.of(
                                user(UserStatus.ACTIVE, NOW)
                        )
                );

        when(accounts.findByUserId(userId))
                .thenReturn(
                        Optional.of(
                                CustomerAccount.create(
                                        userId,
                                        NOW
                                )
                        )
                );

        var identity = resolver.resolve(family())
                .orElseThrow();

        assertEquals(userId, identity.userId());

        assertNull(identity.tenantId());

        assertEquals(
                AuthenticationContext.CUSTOMER,
                identity.context()
        );

        assertEquals(
                AuthenticationRole.CUSTOMER,
                identity.role()
        );
    }

    @ParameterizedTest
    @EnumSource(
            value = AuthenticationContext.class,
            names = {"PLATFORM", "TENANT"}
    )
    void shouldRejectOtherAuthenticationContexts(
            AuthenticationContext context
    ) {

        UUID tenantId =
                context == AuthenticationContext.TENANT
                        ? UUID.randomUUID()
                        : null;

        RefreshSessionFamily family =
                RefreshSessionFamily.create(
                        userId,
                        tenantId,
                        context,
                        NOW
                );

        assertTrue(
                resolver.resolve(family).isEmpty()
        );

        verifyNoInteractions(users, accounts);
    }

    @ParameterizedTest
    @EnumSource(
            value = UserStatus.class,
            names = {"BLOCKED", "DISABLED"}
    )
    void shouldRejectInactiveUser(UserStatus status) {

        when(users.findById(userId))
                .thenReturn(
                        Optional.of(user(status, NOW))
                );

        assertTrue(
                resolver.resolve(family()).isEmpty()
        );

        verifyNoInteractions(accounts);
    }

    @Test
    void shouldRejectUnverifiedEmail() {

        when(users.findById(userId))
                .thenReturn(
                        Optional.of(
                                user(UserStatus.ACTIVE, null)
                        )
                );

        assertTrue(
                resolver.resolve(family()).isEmpty()
        );

        verifyNoInteractions(accounts);
    }

    @Test
    void shouldRejectMissingCustomerAccount() {

        when(users.findById(userId))
                .thenReturn(
                        Optional.of(
                                user(UserStatus.ACTIVE, NOW)
                        )
                );

        when(accounts.findByUserId(userId))
                .thenReturn(Optional.empty());

        assertTrue(
                resolver.resolve(family()).isEmpty()
        );
    }

    @Test
    void shouldRejectDisabledCustomerAccount() {

        when(users.findById(userId))
                .thenReturn(
                        Optional.of(
                                user(UserStatus.ACTIVE, NOW)
                        )
                );

        when(accounts.findByUserId(userId))
                .thenReturn(
                        Optional.of(
                                CustomerAccount.create(
                                        userId,
                                        NOW
                                ).disable(NOW.plusSeconds(1))
                        )
                );

        assertTrue(
                resolver.resolve(family()).isEmpty()
        );
    }

    @Test
    void shouldRejectRevokedFamily() {

        RefreshSessionFamily revoked =
                family().revoke(
                        NOW.plusSeconds(1),
                        "LOGOUT"
                );

        assertTrue(
                resolver.resolve(revoked).isEmpty()
        );

        verifyNoInteractions(users, accounts);
    }

    @Test
    void shouldRejectNullFamily() {

        assertTrue(
                resolver.resolve(null).isEmpty()
        );

        verifyNoInteractions(users, accounts);
    }

    private RefreshSessionFamily family() {

        return RefreshSessionFamily.create(
                userId,
                null,
                AuthenticationContext.CUSTOMER,
                NOW
        );
    }

    private User user(
            UserStatus status,
            Instant verifiedAt
    ) {

        return new User(
                userId,
                "customer@spaflow.test",
                "encoded-password",
                "Cliente SpaFlow",
                status,
                verifiedAt,
                NOW,
                NOW
        );
    }
}
