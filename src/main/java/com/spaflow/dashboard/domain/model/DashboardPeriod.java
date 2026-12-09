package com.spaflow.dashboard.domain.model;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

public record DashboardPeriod(

        LocalDate from,

        LocalDate to

) {

    public static final long MAX_DAYS = 366;

    public DashboardPeriod {

        Objects.requireNonNull(from, "Data inicial obrigatória.");

        Objects.requireNonNull(to, "Data final obrigatória.");

        if (to.isBefore(from)) {

            throw new IllegalArgumentException(
                    "A data final não pode ser anterior à inicial."
            );
        }

        long days = ChronoUnit.DAYS.between(from, to) + 1;

        if (days > MAX_DAYS) {

            throw new IllegalArgumentException(
                    "O período máximo permitido é de 366 dias."
            );
        }

        if (to.equals(LocalDate.MAX)) {

            throw new IllegalArgumentException(
                    "Data final inválida."
            );
        }
    }

    public long days() {

        return ChronoUnit.DAYS.between(from, to) + 1;
    }

    public Instant fromInclusive(ZoneId zoneId) {

        Objects.requireNonNull(zoneId);

        return from.atStartOfDay(zoneId)
                .toInstant();
    }

    public Instant toExclusive(ZoneId zoneId) {

        Objects.requireNonNull(zoneId);

        return to.plusDays(1)
                .atStartOfDay(zoneId)
                .toInstant();
    }
}
