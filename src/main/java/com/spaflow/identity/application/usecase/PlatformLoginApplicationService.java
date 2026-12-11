package com.spaflow.identity.application.usecase;

import com.spaflow.identity.application.exception.InvalidCredentialsException;
import com.spaflow.identity.application.port.in.PlatformLoginUseCase;
import com.spaflow.identity.application.port.in.ScopedAuthenticatedIdentity;
import com.spaflow.identity.application.port.out.PlatformRoleRepositoryPort;
import com.spaflow.identity.domain.model.AuthenticationRole;
import com.spaflow.identity.domain.model.User;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PlatformLoginApplicationService
        implements PlatformLoginUseCase {

    private final GlobalCredentialAuthenticationService
            credentials;

    private final PlatformRoleRepositoryPort platformRoles;

    public PlatformLoginApplicationService(
            GlobalCredentialAuthenticationService credentials,
            PlatformRoleRepositoryPort platformRoles
    ) {
        this.credentials = credentials;
        this.platformRoles = platformRoles;
    }

    @Override
    @Transactional(readOnly = true)
    public ScopedAuthenticatedIdentity login(
            String email,
            String password
    ) {

        User user = credentials.authenticate(
                email,
                password
        );

        AuthenticationRole role = platformRoles
                .findActiveRoleByUserId(user.id())
                .filter(AuthenticationRole::isPlatform)
                .orElseThrow(
                        InvalidCredentialsException::new
                );

        return ScopedAuthenticatedIdentity.platform(
                user.id(),
                user.email(),
                user.fullName(),
                role
        );
    }
}
