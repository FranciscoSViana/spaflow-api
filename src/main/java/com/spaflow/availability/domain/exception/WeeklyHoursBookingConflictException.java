package com.spaflow.availability.domain.exception;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

public class WeeklyHoursBookingConflictException
        extends RuntimeException {

    private final List<UUID> affectedBookingIds;

    public WeeklyHoursBookingConflictException(
            List<UUID> affectedBookingIds
    ) {

        super(
                "A alteração do expediente afeta "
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
