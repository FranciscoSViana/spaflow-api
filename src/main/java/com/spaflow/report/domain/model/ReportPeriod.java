package com.spaflow.report.domain.model;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

public record ReportPeriod(
        LocalDate from,
        LocalDate to
) {

    public static final int MAX_DAYS = 366;

    public ReportPeriod {

        Objects.requireNonNull(from);
        Objects.requireNonNull(to);

        if (from.isAfter(to)
                || to.equals(LocalDate.MAX)
                || ChronoUnit.DAYS.between(from, to) >= MAX_DAYS) {

            throw new IllegalArgumentException(
                    "Período do relatório inválido."
            );
        }

        if (from.getYear() < 1900 || to.getYear() > 9999) {

            throw new IllegalArgumentException(
                    "Data fora do intervalo permitido."
            );
        }
    }

    public Instant fromInclusive(ZoneId timezone) {

        return from.atStartOfDay(timezone).toInstant();
    }

    public Instant toExclusive(ZoneId timezone) {

        return to.plusDays(1)
                .atStartOfDay(timezone)
                .toInstant();
    }
}
