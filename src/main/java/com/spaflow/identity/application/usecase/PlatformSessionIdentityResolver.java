package com.spaflow.identity.application.usecase;

import com.spaflow.identity.application.port.in.ScopedAuthenticatedIdentity;
import com.spaflow.identity.application.port.out.PlatformRoleRepositoryPort;
import com.spaflow.identity.application.port.out.UserRepositoryPort;
import com.spaflow.identity.domain.model.AuthenticationContext;
import com.spaflow.identity.domain.model.AuthenticationRole;
import com.spaflow.identity.domain.model.RefreshSessionFamily;
import org.springframework.stereotype.Service;

import java.util.Optional;

@Service
public class PlatformSessionIdentityResolver {

    private final UserRepositoryPort users;
    private final PlatformRoleRepositoryPort platformRoles;

    public PlatformSessionIdentityResolver(
            UserRepositoryPort users,
            PlatformRoleRepositoryPort platformRoles
    ) {
        this.users = users;
        this.platformRoles = platformRoles;
    }

    public Optional<ScopedAuthenticatedIdentity> resolve(
            RefreshSessionFamily family
    ) {

        if (family == null
                || !family.isActive()
                || family.tenantId() != null
                || !family.belongsToContext(
                AuthenticationContext.PLATFORM
        )) {

            return Optional.empty();
        }

        return users.findById(family.userId())
                .filter(user -> user.canAuthenticate()
                        && user.emailVerifiedAt() != null)
                .flatMap(user ->
                        platformRoles
                                .findActiveRoleByUserId(user.id())
                                .filter(AuthenticationRole::isPlatform)
                                .map(role ->
                                        ScopedAuthenticatedIdentity.platform(
                                                user.id(),
                                                user.email(),
                                                user.fullName(),
                                                role
                                        )
                                )
                );
    }
}
