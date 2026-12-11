package com.spaflow.identity.application.usecase;

import com.spaflow.identity.application.port.in.RegisterCustomerAccountUseCase;
import com.spaflow.identity.application.port.out.CustomerAccountRepositoryPort;
import com.spaflow.identity.application.port.out.PasswordHasherPort;
import com.spaflow.identity.application.port.out.UserRepositoryPort;
import com.spaflow.identity.domain.model.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

@Service
public class RegisterCustomerAccountApplicationService
        implements RegisterCustomerAccountUseCase {

    private final UserRepositoryPort users;

    private final CustomerAccountRepositoryPort accounts;

    private final PasswordHasherPort passwordHasher;

    private final CustomerAccountTokenService tokenService;

    private final Clock clock;

    public RegisterCustomerAccountApplicationService(
            UserRepositoryPort users,
            CustomerAccountRepositoryPort accounts,
            PasswordHasherPort passwordHasher,
            CustomerAccountTokenService tokenService,
            Clock clock
    ) {

        this.users = users;
        this.accounts = accounts;
        this.passwordHasher = passwordHasher;
        this.tokenService = tokenService;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void register(
            String fullName,
            String email,
            String password
    ) {

        CustomerPasswordPolicy.validate(password);

        if (email == null || email.isBlank()) {

            throw new IllegalArgumentException(
                    "E-mail obrigatório."
            );
        }

        String normalizedEmail =
                email.trim().toLowerCase(Locale.ROOT);

        Instant now = clock.instant();

        User candidate = new User(
                UUID.randomUUID(),
                normalizedEmail,
                passwordHasher.hash(password),
                fullName,
                UserStatus.ACTIVE,
                null,
                now,
                now
        );

        if (users.existsByEmail(normalizedEmail)) {

            // Não sobrescreve credenciais existentes.
            // Não concede autorização CUSTOMER automaticamente.
            return;
        }

        User user = users.save(candidate);

        accounts.save(
                CustomerAccount.create(
                        user.id(),
                        now
                )
        );

        tokenService.issue(
                user,
                CustomerAccountTokenPurpose.EMAIL_VERIFICATION
        );
    }
}
