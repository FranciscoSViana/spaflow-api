package com.spaflow.availability.domain.exception;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

public class TimeBlockBookingConflictException extends RuntimeException {

    private final List<UUID> affectedBookingIds;

    public TimeBlockBookingConflictException(
            List<UUID> affectedBookingIds
    ) {

        super(
                "O bloqueio de agenda afeta "
                        + "agendamentos existentes."
        );

        this.affectedBookingIds = List.copyOf(
                Objects.requireNonNull(affectedBookingIds)
        );
    }

    public List<UUID> getAffectedBookingIds() {
        return affectedBookingIds;
    }

    public int getAffectedBookingCount() {
        return affectedBookingIds.size();
    }
}
