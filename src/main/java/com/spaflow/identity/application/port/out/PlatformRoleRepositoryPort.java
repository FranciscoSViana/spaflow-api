package com.spaflow.identity.application.port.out;

import com.spaflow.identity.domain.model.AuthenticationRole;

import java.util.Optional;
import java.util.UUID;

public interface PlatformRoleRepositoryPort {

    Optional<AuthenticationRole> findActiveRoleByUserId(
            UUID userId
    );
}
