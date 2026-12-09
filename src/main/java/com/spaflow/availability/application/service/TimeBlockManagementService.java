package com.spaflow.availability.application.usecase;

import com.spaflow.availability.application.port.out.TimeBlockManagementRepositoryPort;
import com.spaflow.availability.domain.exception.TimeBlockMutationConflictException;
import com.spaflow.availability.domain.exception.TimeBlockNotFoundException;
import com.spaflow.availability.domain.model.TimeBlock;
import com.spaflow.shared.application.port.out.ScheduleLockPort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import static com.spaflow.availability.domain.exception.TimeBlockMutationConflictException.Reason.*;

@Service
public class TimeBlockManagementService {

    private final TimeBlockManagementRepositoryPort repository;

    private final ScheduleLockPort scheduleLock;

    private final TimeBlockBookingProtectionService bookingProtection;

    private final Clock clock;

    public TimeBlockManagementService(
            TimeBlockManagementRepositoryPort repository,
            ScheduleLockPort scheduleLock,
            TimeBlockBookingProtectionService bookingProtection,
            Clock clock
    ) {
        this.repository = repository;
        this.scheduleLock = scheduleLock;
        this.bookingProtection = bookingProtection;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public TimeBlock find(
            UUID tenantId,
            UUID blockId
    ) {

        validateIdentifiers(tenantId, blockId);

        return repository.findById(
                tenantId,
                blockId
        ).orElseThrow(
                TimeBlockNotFoundException::new
        );
    }

    @Transactional
    public TimeBlock update(
            UUID tenantId,
            UUID blockId,
            Instant start,
            Instant end,
            String reason
    ) {

        validateIdentifiers(tenantId, blockId);

        scheduleLock.acquire(tenantId);

        TimeBlock current = findForUpdate(
                tenantId,
                blockId
        );

        Instant now = clock.instant();

        validateMutation(current, now);

        TimeBlock candidate = new TimeBlock(
                current.id(),
                current.tenantId(),
                current.professionalId(),
                start,
                end,
                reason
        );

        if (candidate.equals(current)) {
            return current;
        }

        if (!candidate.start().isAfter(now)) {
            throw new TimeBlockMutationConflictException(
                    INVALID_NEW_PERIOD
            );
        }

        bookingProtection.validateCreation(candidate);

        if (!repository.update(candidate)) {
            throw new TimeBlockMutationConflictException(
                    CONCURRENT_MODIFICATION
            );
        }

        return candidate;
    }

    @Transactional
    public void cancel(
            UUID tenantId,
            UUID blockId,
            UUID actorId
    ) {

        validateIdentifiers(tenantId, blockId);

        Objects.requireNonNull(
                actorId,
                "Responsável obrigatório."
        );

        scheduleLock.acquire(tenantId);

        TimeBlock current = findForUpdate(
                tenantId,
                blockId
        );

        // Preserva o primeiro responsável e a primeira data.
        if (current.isCancelled()) {
            return;
        }

        Instant now = clock.instant();

        validateMutation(current, now);

        boolean cancelled = repository.cancel(
                tenantId,
                blockId,
                now,
                actorId
        );

        if (!cancelled) {
            throw new TimeBlockMutationConflictException(
                    CONCURRENT_MODIFICATION
            );
        }
    }

    private TimeBlock findForUpdate(
            UUID tenantId,
            UUID blockId
    ) {

        return repository.findByIdForUpdate(
                tenantId,
                blockId
        ).orElseThrow(
                TimeBlockNotFoundException::new
        );
    }

    private void validateMutation(
            TimeBlock current,
            Instant now
    ) {

        if (current.isCancelled()) {
            throw new TimeBlockMutationConflictException(
                    ALREADY_CANCELLED
            );
        }

        if (current.isEnded(now)) {
            throw new TimeBlockMutationConflictException(
                    ALREADY_ENDED
            );
        }

        if (!current.start().isAfter(now)) {
            throw new TimeBlockMutationConflictException(
                    ALREADY_STARTED
            );
        }
    }

    private void validateIdentifiers(
            UUID tenantId,
            UUID blockId
    ) {

        Objects.requireNonNull(
                tenantId,
                "Tenant obrigatório."
        );

        Objects.requireNonNull(
                blockId,
                "Bloqueio obrigatório."
        );
    }
}
