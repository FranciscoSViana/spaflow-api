package com.spaflow.identity.application.port.out;

import com.spaflow.identity.domain.model.TenantLoginSelection;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface TenantLoginSelectionRepositoryPort {

    void save(TenantLoginSelection selection);

    Optional<TenantLoginSelection> findByTokenHashForUpdate(
            String tokenHash
    );

    boolean consume(
            UUID selectionId,
            Instant consumedAt
    );
}
