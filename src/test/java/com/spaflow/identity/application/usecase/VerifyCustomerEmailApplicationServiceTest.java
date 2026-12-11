package com.spaflow.identity.application.usecase;

import com.spaflow.identity.application.exception.InvalidCustomerAccountTokenException;
import com.spaflow.identity.application.port.out.*;
import com.spaflow.identity.domain.model.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class VerifyCustomerEmailApplicationServiceTest {

    private static final Instant NOW =
            Instant.parse("2026-12-10T12:00:00Z");

    private static final String RAW_TOKEN =
            "A".repeat(43);

    private static final String TOKEN_HASH =
            "a".repeat(64);

    private static final String FINGERPRINT =
            "b".repeat(64);

    private static final String PASSWORD =
            "New-Secure-Password-123";

    private static final String OLD_HASH =
            "initial-password-hash";

    private static final String NEW_HASH =
            "verified-password-hash";

    private static final CustomerAccountTokenPurpose PURPOSE =
            CustomerAccountTokenPurpose.EMAIL_VERIFICATION;

    private CustomerAccountRepositoryPort accounts;

    private CustomerAccountTokenRepositoryPort tokens;

    private UserRepositoryPort users;

    private CustomerAccountTokenService tokenService;

    private CustomerCredentialMutationPort credentials;

    private PasswordHasherPort passwordHasher;

    private VerifyCustomerEmailApplicationService service;

    private UUID userId;

    private User user;

    private CustomerAccountToken token;

    @BeforeEach
    void setUp() {

        accounts =
                mock(CustomerAccountRepositoryPort.class);

        tokens =
                mock(CustomerAccountTokenRepositoryPort.class);

        users =
                mock(UserRepositoryPort.class);

        tokenService =
                mock(CustomerAccountTokenService.class);

        credentials =
                mock(CustomerCredentialMutationPort.class);

        passwordHasher =
                mock(PasswordHasherPort.class);

        service =
                new VerifyCustomerEmailApplicationService(
                        accounts,
                        tokens,
                        users,
                        tokenService,
                        credentials,
                        passwordHasher,
                        Clock.fixed(NOW, ZoneOffset.UTC)
                );

        userId = UUID.randomUUID();

        user = new User(
                userId,
                "customer@spaflow.test",
                OLD_HASH,
                "Cliente SpaFlow",
                UserStatus.ACTIVE,
                null,
                NOW.minusSeconds(300),
                NOW.minusSeconds(300)
        );

        token = CustomerAccountToken.create(
                userId,
                PURPOSE,
                TOKEN_HASH,
                FINGERPRINT,
                NOW.minusSeconds(60)
        );
    }

    @Test
    void shouldVerifyEmailAndReplaceInitialPassword() {

        prepareValidToken();

        service.verify(
                RAW_TOKEN,
                PASSWORD
        );

        var ordered = inOrder(
                passwordHasher,
                tokens,
                credentials
        );

        ordered.verify(passwordHasher)
                .hash(PASSWORD);

        ordered.verify(tokens)
                .consume(token.id(), NOW);

        ordered.verify(credentials)
                .verifyEmailAndSetPassword(
                        userId,
                        user.email(),
                        OLD_HASH,
                        NEW_HASH,
                        NOW
                );

        ordered.verify(tokens)
                .revokeOutstanding(
                        userId,
                        PURPOSE,
                        NOW
                );

        ordered.verify(tokens)
                .revokeOutstanding(
                        userId,
                        CustomerAccountTokenPurpose.PASSWORD_RESET,
                        NOW
                );

        verify(users, never()).save(any());
    }

    @Test
    void shouldRejectMalformedToken() {

        assertThrows(
                InvalidCustomerAccountTokenException.class,
                () -> service.verify(
                        "invalid",
                        PASSWORD
                )
        );

        verifyNoInteractions(
                accounts,
                tokens,
                users,
                credentials
        );
    }

    @Test
    void shouldRejectWeakPassword() {

        assertThrows(
                IllegalArgumentException.class,
                () -> service.verify(
                        RAW_TOKEN,
                        "123"
                )
        );

        verifyNoInteractions(
                accounts,
                tokens,
                users,
                credentials
        );
    }

    @Test
    void shouldRejectUnknownToken() {

        when(tokenService.tokenHash(
                RAW_TOKEN,
                PURPOSE
        )).thenReturn(TOKEN_HASH);

        when(tokens.findByTokenHash(TOKEN_HASH))
                .thenReturn(Optional.empty());

        assertThrows(
                InvalidCustomerAccountTokenException.class,
                () -> service.verify(
                        RAW_TOKEN,
                        PASSWORD
                )
        );

        verifyNoInteractions(credentials);
    }

    @Test
    void shouldRejectExpiredToken() {

        prepareValidToken();

        CustomerAccountToken expired =
                CustomerAccountToken.create(
                        userId,
                        PURPOSE,
                        TOKEN_HASH,
                        FINGERPRINT,
                        NOW.minusSeconds(3600)
                );

        when(tokens.findByTokenHashForUpdate(TOKEN_HASH))
                .thenReturn(Optional.of(expired));

        assertThrows(
                InvalidCustomerAccountTokenException.class,
                () -> service.verify(
                        RAW_TOKEN,
                        PASSWORD
                )
        );

        verifyNoInteractions(
                credentials,
                passwordHasher
        );
    }

    @Test
    void shouldRejectChangedCredentials() {

        prepareValidToken();

        when(tokenService.matchesCredential(token, user))
                .thenReturn(false);

        assertThrows(
                InvalidCustomerAccountTokenException.class,
                () -> service.verify(
                        RAW_TOKEN,
                        PASSWORD
                )
        );

        verifyNoInteractions(credentials);
    }

    @Test
    void shouldRejectAlreadyVerifiedEmail() {

        prepareValidToken();

        User verified = new User(
                userId,
                user.email(),
                OLD_HASH,
                user.fullName(),
                UserStatus.ACTIVE,
                NOW,
                user.createdAt(),
                NOW
        );

        when(users.findById(userId))
                .thenReturn(Optional.of(verified));

        assertThrows(
                InvalidCustomerAccountTokenException.class,
                () -> service.verify(
                        RAW_TOKEN,
                        PASSWORD
                )
        );

        verifyNoInteractions(credentials);
    }

    @Test
    void shouldRejectConsumedToken() {

        prepareValidToken();

        when(tokens.consume(token.id(), NOW))
                .thenReturn(false);

        assertThrows(
                InvalidCustomerAccountTokenException.class,
                () -> service.verify(
                        RAW_TOKEN,
                        PASSWORD
                )
        );

        verifyNoInteractions(credentials);
    }

    @Test
    void shouldRejectConcurrentCredentialMutation() {

        prepareValidToken();

        when(credentials.verifyEmailAndSetPassword(
                userId,
                user.email(),
                OLD_HASH,
                NEW_HASH,
                NOW
        )).thenReturn(false);

        assertThrows(
                InvalidCustomerAccountTokenException.class,
                () -> service.verify(
                        RAW_TOKEN,
                        PASSWORD
                )
        );

        verify(tokens, never())
                .revokeOutstanding(
                        any(),
                        any(),
                        any()
                );
    }

    @Test
    void shouldRejectDisabledCustomerAccount() {

        prepareValidToken();

        when(accounts.findByUserIdForUpdate(userId))
                .thenReturn(
                        Optional.of(
                                CustomerAccount.create(
                                        userId,
                                        NOW.minusSeconds(300)
                                ).disable(NOW)
                        )
                );

        assertThrows(
                InvalidCustomerAccountTokenException.class,
                () -> service.verify(
                        RAW_TOKEN,
                        PASSWORD
                )
        );

        verifyNoInteractions(credentials);
    }

    private void prepareValidToken() {

        when(tokenService.tokenHash(
                RAW_TOKEN,
                PURPOSE
        )).thenReturn(TOKEN_HASH);

        when(tokens.findByTokenHash(TOKEN_HASH))
                .thenReturn(Optional.of(token));

        when(accounts.findByUserIdForUpdate(userId))
                .thenReturn(
                        Optional.of(
                                CustomerAccount.create(
                                        userId,
                                        NOW.minusSeconds(300)
                                )
                        )
                );

        when(tokens.findByTokenHashForUpdate(TOKEN_HASH))
                .thenReturn(Optional.of(token));

        when(users.findById(userId))
                .thenReturn(Optional.of(user));

        when(tokenService.matchesCredential(token, user))
                .thenReturn(true);

        when(passwordHasher.hash(PASSWORD))
                .thenReturn(NEW_HASH);

        when(tokens.consume(token.id(), NOW))
                .thenReturn(true);

        when(credentials.verifyEmailAndSetPassword(
                userId,
                user.email(),
                OLD_HASH,
                NEW_HASH,
                NOW
        )).thenReturn(true);
    }
}
