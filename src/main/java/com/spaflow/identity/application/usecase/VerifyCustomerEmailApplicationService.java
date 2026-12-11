package com.spaflow.identity.application.usecase;

import com.spaflow.identity.application.exception.InvalidCustomerAccountTokenException;
import com.spaflow.identity.application.port.in.VerifyCustomerEmailUseCase;
import com.spaflow.identity.application.port.out.*;
import com.spaflow.identity.domain.model.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;

@Service
public class VerifyCustomerEmailApplicationService
        implements VerifyCustomerEmailUseCase {

    private static final CustomerAccountTokenPurpose PURPOSE =
            CustomerAccountTokenPurpose.EMAIL_VERIFICATION;

    private final CustomerAccountRepositoryPort accounts;

    private final CustomerAccountTokenRepositoryPort tokens;

    private final UserRepositoryPort users;

    private final CustomerAccountTokenService tokenService;

    private final CustomerCredentialMutationPort credentials;

    private final PasswordHasherPort passwordHasher;

    private final Clock clock;

    public VerifyCustomerEmailApplicationService(
            CustomerAccountRepositoryPort accounts,
            CustomerAccountTokenRepositoryPort tokens,
            UserRepositoryPort users,
            CustomerAccountTokenService tokenService,
            CustomerCredentialMutationPort credentials,
            PasswordHasherPort passwordHasher,
            Clock clock
    ) {

        this.accounts = accounts;
        this.tokens = tokens;
        this.users = users;
        this.tokenService = tokenService;
        this.credentials = credentials;
        this.passwordHasher = passwordHasher;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void verify(
            String rawToken,
            String password
    ) {

        CustomerPasswordPolicy.validate(password);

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

        if (!token.canConsume(PURPOSE, clock.instant())) {

            throw new InvalidCustomerAccountTokenException();
        }

        User user = users.findById(token.userId())
                .filter(User::canAuthenticate)
                .filter(current ->
                        current.emailVerifiedAt() == null
                )
                .orElseThrow(
                        InvalidCustomerAccountTokenException::new
                );

        if (!tokenService.matchesCredential(token, user)) {

            throw new InvalidCustomerAccountTokenException();
        }

        String newPasswordHash =
                passwordHasher.hash(password);

        Instant now = clock.instant();

        if (!tokens.consume(token.id(), now)) {

            throw new InvalidCustomerAccountTokenException();
        }

        boolean verified =
                credentials.verifyEmailAndSetPassword(
                        user.id(),
                        user.email(),
                        user.passwordHash(),
                        newPasswordHash,
                        now
                );

        if (!verified) {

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
    }
}
