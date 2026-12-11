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

class ResetCustomerPasswordApplicationServiceTest {

    private static final Instant NOW =
            Instant.parse("2026-12-10T12:00:00Z");

    private static final String RAW_TOKEN =
            "A".repeat(43);

    private static final String TOKEN_HASH =
            "a".repeat(64);

    private static final String FINGERPRINT =
            "b".repeat(64);

    private static final String NEW_PASSWORD =
            "New-Secure-Password-123";

    private static final String OLD_HASH =
            "old-password-hash";

    private static final String NEW_HASH =
            "new-password-hash";

    private static final CustomerAccountTokenPurpose PURPOSE =
            CustomerAccountTokenPurpose.PASSWORD_RESET;

    private CustomerAccountRepositoryPort accounts;

    private CustomerAccountTokenRepositoryPort tokens;

    private UserRepositoryPort users;

    private CustomerAccountTokenService tokenService;

    private PasswordHasherPort passwordHasher;

    private CustomerCredentialMutationPort credentials;

    private GlobalSessionRevocationPort sessions;

    private ResetCustomerPasswordApplicationService service;

    private UUID userId;

    private CustomerAccountToken token;

    private User user;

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

        passwordHasher =
                mock(PasswordHasherPort.class);

        credentials =
                mock(CustomerCredentialMutationPort.class);

        sessions =
                mock(GlobalSessionRevocationPort.class);

        service =
                new ResetCustomerPasswordApplicationService(
                        accounts,
                        tokens,
                        users,
                        tokenService,
                        passwordHasher,
                        credentials,
                        sessions,
                        Clock.fixed(NOW, ZoneOffset.UTC)
                );

        userId = UUID.randomUUID();

        token = CustomerAccountToken.create(
                userId,
                PURPOSE,
                TOKEN_HASH,
                FINGERPRINT,
                NOW.minusSeconds(60)
        );

        user = new User(
                userId,
                "customer@spaflow.test",
                OLD_HASH,
                "Cliente SpaFlow",
                UserStatus.ACTIVE,
                NOW.minusSeconds(3600),
                NOW.minusSeconds(3600),
                NOW.minusSeconds(3600)
        );
    }

    @Test
    void shouldResetPasswordAndRevokeAllSessions() {

        prepareValidToken();

        service.reset(
                RAW_TOKEN,
                NEW_PASSWORD
        );

        var ordered = inOrder(
                tokens,
                credentials,
                sessions
        );

        ordered.verify(tokens).consume(
                token.id(),
                NOW
        );

        ordered.verify(credentials).replacePassword(
                userId,
                OLD_HASH,
                NEW_HASH,
                NOW
        );

        ordered.verify(tokens).revokeOutstanding(
                userId,
                CustomerAccountTokenPurpose.EMAIL_VERIFICATION,
                NOW
        );

        ordered.verify(tokens).revokeOutstanding(
                userId,
                PURPOSE,
                NOW
        );

        ordered.verify(sessions).revokeAll(
                userId,
                NOW
        );
    }

    @Test
    void shouldRejectInvalidTokenFormat() {

        assertThrows(
                InvalidCustomerAccountTokenException.class,
                () -> service.reset(
                        "invalid",
                        NEW_PASSWORD
                )
        );

        verifyNoInteractions(
                accounts,
                tokens,
                users,
                credentials,
                sessions
        );
    }

    @Test
    void shouldRejectWeakPassword() {

        assertThrows(
                IllegalArgumentException.class,
                () -> service.reset(
                        RAW_TOKEN,
                        "123"
                )
        );

        verifyNoInteractions(
                accounts,
                tokens,
                users,
                credentials,
                sessions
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
                () -> service.reset(
                        RAW_TOKEN,
                        NEW_PASSWORD
                )
        );

        verifyNoInteractions(
                credentials,
                sessions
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
                                        NOW.minusSeconds(100)
                                ).disable(NOW)
                        )
                );

        assertThrows(
                InvalidCustomerAccountTokenException.class,
                () -> service.reset(
                        RAW_TOKEN,
                        NEW_PASSWORD
                )
        );

        verifyNoInteractions(
                credentials,
                sessions
        );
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
                        NOW.minusSeconds(1800)
                );

        when(tokens.findByTokenHashForUpdate(TOKEN_HASH))
                .thenReturn(Optional.of(expired));

        assertThrows(
                InvalidCustomerAccountTokenException.class,
                () -> service.reset(
                        RAW_TOKEN,
                        NEW_PASSWORD
                )
        );

        verifyNoInteractions(
                credentials,
                sessions
        );
    }

    @Test
    void shouldRejectChangedCredentials() {

        prepareValidToken();

        when(tokenService.matchesCredential(token, user))
                .thenReturn(false);

        assertThrows(
                InvalidCustomerAccountTokenException.class,
                () -> service.reset(
                        RAW_TOKEN,
                        NEW_PASSWORD
                )
        );

        verify(tokens, never()).consume(
                any(),
                any()
        );

        verifyNoInteractions(
                credentials,
                sessions
        );
    }

    @Test
    void shouldRejectAlreadyConsumedToken() {

        prepareValidToken();

        when(tokens.consume(token.id(), NOW))
                .thenReturn(false);

        assertThrows(
                InvalidCustomerAccountTokenException.class,
                () -> service.reset(
                        RAW_TOKEN,
                        NEW_PASSWORD
                )
        );

        verifyNoInteractions(
                credentials,
                sessions
        );
    }

    @Test
    void shouldRejectConcurrentPasswordMutation() {

        prepareValidToken();

        when(credentials.replacePassword(
                userId,
                OLD_HASH,
                NEW_HASH,
                NOW
        )).thenReturn(false);

        assertThrows(
                InvalidCustomerAccountTokenException.class,
                () -> service.reset(
                        RAW_TOKEN,
                        NEW_PASSWORD
                )
        );

        verifyNoInteractions(sessions);

        verify(tokens, never()).revokeOutstanding(
                any(),
                any(),
                any()
        );
    }

    @Test
    void shouldRejectUnverifiedUser() {

        prepareValidToken();

        User unverified = new User(
                userId,
                user.email(),
                OLD_HASH,
                user.fullName(),
                UserStatus.ACTIVE,
                null,
                user.createdAt(),
                user.updatedAt()
        );

        when(users.findById(userId))
                .thenReturn(Optional.of(unverified));

        assertThrows(
                InvalidCustomerAccountTokenException.class,
                () -> service.reset(
                        RAW_TOKEN,
                        NEW_PASSWORD
                )
        );

        verifyNoInteractions(
                credentials,
                sessions
        );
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
                                        NOW.minusSeconds(3600)
                                )
                        )
                );

        when(tokens.findByTokenHashForUpdate(TOKEN_HASH))
                .thenReturn(Optional.of(token));

        when(users.findById(userId))
                .thenReturn(Optional.of(user));

        when(tokenService.matchesCredential(token, user))
                .thenReturn(true);

        when(passwordHasher.hash(NEW_PASSWORD))
                .thenReturn(NEW_HASH);

        when(tokens.consume(token.id(), NOW))
                .thenReturn(true);

        when(credentials.replacePassword(
                userId,
                OLD_HASH,
                NEW_HASH,
                NOW
        )).thenReturn(true);
    }
}
