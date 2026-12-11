package com.spaflow.identity.application.usecase;

import com.spaflow.identity.application.exception.InvalidCredentialsException;
import com.spaflow.identity.application.port.out.CustomerAccountRepositoryPort;
import com.spaflow.identity.domain.model.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CustomerLoginApplicationServiceTest {

    private static final Instant NOW =
            Instant.parse("2026-12-10T12:00:00Z");

    private static final String EMAIL =
            "customer@spaflow.test";

    private static final String PASSWORD =
            "Customer-Test-Password!";

    private GlobalCredentialAuthenticationService credentials;

    private CustomerAccountRepositoryPort accounts;

    private CustomerLoginApplicationService service;

    private User user;

    @BeforeEach
    void setUp() {

        credentials =
                mock(GlobalCredentialAuthenticationService.class);

        accounts =
                mock(CustomerAccountRepositoryPort.class);

        service = new CustomerLoginApplicationService(
                credentials,
                accounts
        );

        user = new User(
                UUID.randomUUID(),
                EMAIL,
                "encoded-password",
                "Cliente SpaFlow",
                UserStatus.ACTIVE,
                NOW,
                NOW,
                NOW
        );
    }

    @Test
    void shouldAuthenticateGlobalCustomer() {

        prepareActiveAccount();

        when(credentials.authenticate(EMAIL, PASSWORD))
                .thenReturn(user);

        var identity = service.login(
                EMAIL,
                PASSWORD
        );

        assertEquals(user.id(), identity.userId());

        assertNull(identity.tenantId());

        assertEquals(
                AuthenticationContext.CUSTOMER,
                identity.context()
        );

        assertEquals(
                AuthenticationRole.CUSTOMER,
                identity.role()
        );

        assertEquals(EMAIL, identity.email());

        assertEquals(
                user.fullName(),
                identity.fullName()
        );

        verify(credentials, times(2))
                .authenticate(EMAIL, PASSWORD);

        verify(accounts)
                .findByUserIdForUpdate(user.id());
    }

    @Test
    void shouldRejectUserWithoutCustomerAccount() {

        when(credentials.authenticate(EMAIL, PASSWORD))
                .thenReturn(user);

        when(accounts.findByUserIdForUpdate(user.id()))
                .thenReturn(Optional.empty());

        assertThrows(
                InvalidCredentialsException.class,
                () -> service.login(EMAIL, PASSWORD)
        );

        verify(credentials, times(1))
                .authenticate(EMAIL, PASSWORD);

        verify(accounts)
                .findByUserIdForUpdate(user.id());
    }

    @Test
    void shouldRejectDisabledCustomerAccount() {

        when(credentials.authenticate(EMAIL, PASSWORD))
                .thenReturn(user);

        CustomerAccount disabled =
                CustomerAccount.create(user.id(), NOW)
                        .disable(NOW.plusSeconds(1));

        when(accounts.findByUserIdForUpdate(user.id()))
                .thenReturn(Optional.of(disabled));

        assertThrows(
                InvalidCredentialsException.class,
                () -> service.login(EMAIL, PASSWORD)
        );

        verify(credentials, times(1))
                .authenticate(EMAIL, PASSWORD);
    }

    @Test
    void shouldRejectInvalidCredentials() {

        when(credentials.authenticate(EMAIL, PASSWORD))
                .thenThrow(new InvalidCredentialsException());

        assertThrows(
                InvalidCredentialsException.class,
                () -> service.login(EMAIL, PASSWORD)
        );

        verifyNoInteractions(accounts);
    }

    @Test
    void shouldRevalidateCredentialsAfterAccountLock() {

        prepareActiveAccount();

        when(credentials.authenticate(EMAIL, PASSWORD))
                .thenReturn(user);

        service.login(EMAIL, PASSWORD);

        InOrder order = inOrder(
                credentials,
                accounts
        );

        order.verify(credentials)
                .authenticate(EMAIL, PASSWORD);

        order.verify(accounts)
                .findByUserIdForUpdate(user.id());

        order.verify(credentials)
                .authenticate(EMAIL, PASSWORD);

        order.verifyNoMoreInteractions();
    }

    @Test
    void shouldRejectPasswordChangedWhileWaitingForAccountLock() {

        prepareActiveAccount();

        when(credentials.authenticate(EMAIL, PASSWORD))
                .thenReturn(user)
                .thenThrow(new InvalidCredentialsException());

        assertThrows(
                InvalidCredentialsException.class,
                () -> service.login(EMAIL, PASSWORD)
        );

        InOrder order = inOrder(
                credentials,
                accounts
        );

        order.verify(credentials)
                .authenticate(EMAIL, PASSWORD);

        order.verify(accounts)
                .findByUserIdForUpdate(user.id());

        order.verify(credentials)
                .authenticate(EMAIL, PASSWORD);
    }

    @Test
    void shouldRejectIdentityChangedAfterAccountLock() {

        prepareActiveAccount();

        User anotherUser = new User(
                UUID.randomUUID(),
                EMAIL,
                "another-encoded-password",
                "Outro Cliente",
                UserStatus.ACTIVE,
                NOW,
                NOW,
                NOW
        );

        when(credentials.authenticate(EMAIL, PASSWORD))
                .thenReturn(user, anotherUser);

        assertThrows(
                InvalidCredentialsException.class,
                () -> service.login(EMAIL, PASSWORD)
        );

        verify(credentials, times(2))
                .authenticate(EMAIL, PASSWORD);

        verify(accounts)
                .findByUserIdForUpdate(user.id());

        verify(accounts, never())
                .findByUserIdForUpdate(anotherUser.id());
    }

    @Test
    void shouldUseCurrentIdentityAfterAccountLock() {

        prepareActiveAccount();

        User updatedUser = new User(
                user.id(),
                EMAIL,
                "encoded-password",
                "Cliente SpaFlow Atualizado",
                UserStatus.ACTIVE,
                NOW,
                NOW,
                NOW.plusSeconds(1)
        );

        when(credentials.authenticate(EMAIL, PASSWORD))
                .thenReturn(user, updatedUser);

        var identity = service.login(
                EMAIL,
                PASSWORD
        );

        assertEquals(
                updatedUser.id(),
                identity.userId()
        );

        assertEquals(
                updatedUser.fullName(),
                identity.fullName()
        );

        verify(credentials, times(2))
                .authenticate(EMAIL, PASSWORD);
    }

    private void prepareActiveAccount() {

        when(accounts.findByUserIdForUpdate(user.id()))
                .thenReturn(
                        Optional.of(
                                CustomerAccount.create(
                                        user.id(),
                                        NOW
                                )
                        )
                );
    }
}
