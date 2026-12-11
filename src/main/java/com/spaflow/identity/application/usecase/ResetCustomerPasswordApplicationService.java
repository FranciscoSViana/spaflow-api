package com.spaflow.identity.application.usecase;

import com.spaflow.identity.application.exception.InvalidCustomerAccountTokenException;
import com.spaflow.identity.application.port.in.ResetCustomerPasswordUseCase;
import com.spaflow.identity.application.port.out.*;
import com.spaflow.identity.domain.model.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;

@Service
public class ResetCustomerPasswordApplicationService
        implements ResetCustomerPasswordUseCase {

    private static final CustomerAccountTokenPurpose PURPOSE =
            CustomerAccountTokenPurpose.PASSWORD_RESET;

    private final CustomerAccountRepositoryPort accounts;

    private final CustomerAccountTokenRepositoryPort tokens;

    private final UserRepositoryPort users;

    private final CustomerAccountTokenService tokenService;

    private final PasswordHasherPort passwordHasher;

    private final CustomerCredentialMutationPort credentials;

    private final GlobalSessionRevocationPort sessions;

    private final Clock clock;

    public ResetCustomerPasswordApplicationService(
            CustomerAccountRepositoryPort accounts,
            CustomerAccountTokenRepositoryPort tokens,
            UserRepositoryPort users,
            CustomerAccountTokenService tokenService,
            PasswordHasherPort passwordHasher,
            CustomerCredentialMutationPort credentials,
            GlobalSessionRevocationPort sessions,
            Clock clock
    ) {

        this.accounts = accounts;
        this.tokens = tokens;
        this.users = users;
        this.tokenService = tokenService;
        this.passwordHasher = passwordHasher;
        this.credentials = credentials;
        this.sessions = sessions;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void reset(
            String rawToken,
            String newPassword
    ) {

        CustomerPasswordPolicy.validate(newPassword);

        if (rawToken == null
                || !rawToken.matches("[A-Za-z0-9_-]{43}")) {

            throw new InvalidCustomerAccountTokenException();
        }

        String hash =
                tokenService.tokenHash(rawToken, PURPOSE);

        CustomerAccountToken candidate =
                tokens.findByTokenHash(hash)
                        .orElseThrow(
                                InvalidCustomerAccountTokenException::new
                        );

        accounts.findByUserIdForUpdate(candidate.userId())
                .filter(CustomerAccount::canAuthenticate)
                .orElseThrow(
                        InvalidCustomerAccountTokenException::new
                );

        CustomerAccountToken token =
                tokens.findByTokenHashForUpdate(hash)
                        .orElseThrow(
                                InvalidCustomerAccountTokenException::new
                        );

        Instant now = clock.instant();

        if (!token.canConsume(PURPOSE, now)) {

            throw new InvalidCustomerAccountTokenException();
        }

        User user = users.findById(token.userId())
                .filter(User::canAuthenticate)
                .filter(current ->
                        current.emailVerifiedAt() != null
                )
                .orElseThrow(
                        InvalidCustomerAccountTokenException::new
                );

        if (!tokenService.matchesCredential(token, user)) {

            throw new InvalidCustomerAccountTokenException();
        }

        String newPasswordHash =
                passwordHasher.hash(newPassword);

        now = clock.instant();

        if (!tokens.consume(token.id(), now)) {

            throw new InvalidCustomerAccountTokenException();
        }

        boolean updated = credentials.replacePassword(
                user.id(),
                user.passwordHash(),
                newPasswordHash,
                now
        );

        if (!updated) {

            throw new InvalidCustomerAccountTokenException();
        }

        for (CustomerAccountTokenPurpose purpose :
                CustomerAccountTokenPurpose.values()) {

            tokens.revokeOutstanding(
                    user.id(),
                    purpose,
                    now
            );
        }

        sessions.revokeAll(user.id(), now);
    }
}
