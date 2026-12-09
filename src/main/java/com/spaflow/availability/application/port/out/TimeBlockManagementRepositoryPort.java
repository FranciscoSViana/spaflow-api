package com.spaflow.availability.application.port.out;

import com.spaflow.availability.domain.model.TimeBlock;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface TimeBlockManagementRepositoryPort {

    Optional<TimeBlock> findById(
            UUID tenantId,
            UUID blockId
    );

    Optional<TimeBlock> findByIdForUpdate(
            UUID tenantId,
            UUID blockId
    );

    boolean update(TimeBlock block);

    boolean cancel(
            UUID tenantId,
            UUID blockId,
            Instant cancelledAt,
            UUID cancelledBy
    );
}
