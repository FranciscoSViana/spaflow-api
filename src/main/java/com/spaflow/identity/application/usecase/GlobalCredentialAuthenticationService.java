package com.spaflow.identity.application.usecase;

import com.spaflow.identity.application.exception.InvalidCredentialsException;
import com.spaflow.identity.application.port.out.PasswordHasherPort;
import com.spaflow.identity.application.port.out.UserRepositoryPort;
import com.spaflow.identity.domain.model.User;
import org.springframework.stereotype.Service;

import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

@Service
public class GlobalCredentialAuthenticationService {

    private final UserRepositoryPort users;
    private final PasswordHasherPort passwordHasher;

    private final String dummyPasswordHash;

    public GlobalCredentialAuthenticationService(
            UserRepositoryPort users,
            PasswordHasherPort passwordHasher
    ) {
        this.users = users;
        this.passwordHasher = passwordHasher;

        this.dummyPasswordHash =
                passwordHasher.hash(
                        UUID.randomUUID().toString()
                                + UUID.randomUUID()
                );
    }

    public User authenticate(
            String email,
            String password
    ) {

        if (email == null
                || email.isBlank()
                || email.length() > 254
                || password == null
                || password.isBlank()
                || password.length() > 1024) {

            throw new InvalidCredentialsException();
        }

        String normalizedEmail = email
                .trim()
                .toLowerCase(Locale.ROOT);

        Optional<User> candidate =
                users.findByEmail(normalizedEmail);

        String passwordHash = candidate
                .map(User::passwordHash)
                .orElse(dummyPasswordHash);

        boolean passwordMatches =
                passwordHasher.matches(
                        password,
                        passwordHash
                );

        if (!passwordMatches || candidate.isEmpty()) {
            throw new InvalidCredentialsException();
        }

        User user = candidate.orElseThrow(
                InvalidCredentialsException::new
        );

        if (!user.canAuthenticate()
                || user.emailVerifiedAt() == null) {

            throw new InvalidCredentialsException();
        }

        return user;
    }
}
