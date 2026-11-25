package com.spaflow.identity.application.usecase;

import com.spaflow.identity.application.exception.InvalidCredentialsException;
import com.spaflow.identity.application.port.in.AuthenticatedIdentity;
import com.spaflow.identity.application.port.in.LoginCommand;
import com.spaflow.identity.application.port.in.LoginUseCase;
import com.spaflow.identity.application.port.out.PasswordHasherPort;
import com.spaflow.identity.application.port.out.TenantMembershipRepositoryPort;
import com.spaflow.identity.application.port.out.UserRepositoryPort;
import com.spaflow.identity.domain.model.TenantMembership;
import com.spaflow.identity.domain.model.User;
import com.spaflow.tenant.application.port.out.TenantRepositoryPort;
import com.spaflow.tenant.domain.model.TenantStatus;
import org.springframework.stereotype.Service;

import java.util.Locale;

@Service
public class LoginApplicationService implements LoginUseCase {

    private final UserRepositoryPort userRepository;
    private final TenantMembershipRepositoryPort membershipRepository;
    private final TenantRepositoryPort tenantRepository;
    private final PasswordHasherPort passwordHasher;

    public LoginApplicationService(
            UserRepositoryPort userRepository,
            TenantMembershipRepositoryPort membershipRepository,
            TenantRepositoryPort tenantRepository,
            PasswordHasherPort passwordHasher
    ) {
        this.userRepository = userRepository;
        this.membershipRepository = membershipRepository;
        this.tenantRepository = tenantRepository;
        this.passwordHasher = passwordHasher;
    }

    @Override
    public AuthenticatedIdentity login(LoginCommand command) {

        if (command == null
                || command.email() == null
                || command.email().isBlank()
                || command.password() == null
                || command.password().isBlank()
                || command.tenantId() == null) {
            throw new InvalidCredentialsException();
        }

        String normalizedEmail = command.email()
                .trim()
                .toLowerCase(Locale.ROOT);

        User user = userRepository
                .findByEmail(normalizedEmail)
                .orElseThrow(InvalidCredentialsException::new);

        if (!passwordHasher.matches(
                command.password(),
                user.passwordHash()
        )) {
            throw new InvalidCredentialsException();
        }

        if (!user.canAuthenticate()
                || user.emailVerifiedAt() == null) {
            throw new InvalidCredentialsException();
        }

        boolean tenantActive = tenantRepository
                .findById(command.tenantId())
                .map(tenant -> tenant.getStatus() == TenantStatus.ACTIVE)
                .orElse(false);

        if (!tenantActive) {
            throw new InvalidCredentialsException();
        }

        TenantMembership membership = membershipRepository
                .findByTenantIdAndUserId(
                        command.tenantId(),
                        user.id()
                )
                .orElseThrow(InvalidCredentialsException::new);

        if (!membership.canAccess(command.tenantId())) {
            throw new InvalidCredentialsException();
        }

        return new AuthenticatedIdentity(
                user.id(),
                membership.tenantId(),
                user.email(),
                user.fullName(),
                membership.role()
        );
    }
}
