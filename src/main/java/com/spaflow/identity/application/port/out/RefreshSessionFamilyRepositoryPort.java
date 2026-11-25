package com.spaflow.identity.application.port.out;

import com.spaflow.identity.domain.model.RefreshSessionFamily;

import java.util.Optional;
import java.util.UUID;

public interface RefreshSessionFamilyRepositoryPort {

    RefreshSessionFamily save(RefreshSessionFamily family);

    Optional<RefreshSessionFamily> findByIdForUpdate(UUID id);
}
