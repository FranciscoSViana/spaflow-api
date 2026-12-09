package com.spaflow.report.domain.model;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.*;

class ReportPeriodTest {

    private static final LocalDate DATE =
            LocalDate.of(2026, 12, 8);

    @Test
    void shouldAcceptSingleDay() {

        assertThatCode(
                () -> new ReportPeriod(DATE, DATE)
        ).doesNotThrowAnyException();
    }

    @Test
    void shouldAccept366Days() {

        assertThatCode(
                () -> new ReportPeriod(
                        DATE,
                        DATE.plusDays(365)
                )
        ).doesNotThrowAnyException();
    }

    @Test
    void shouldReject367Days() {

        assertThatThrownBy(
                () -> new ReportPeriod(
                        DATE,
                        DATE.plusDays(366)
                )
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRejectInvertedPeriod() {

        assertThatThrownBy(
                () -> new ReportPeriod(
                        DATE,
                        DATE.minusDays(1)
                )
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldConvertUsingTenantTimezone() {

        var period = new ReportPeriod(DATE, DATE);

        var timezone = ZoneId.of("America/Sao_Paulo");

        assertThat(period.fromInclusive(timezone))
                .isEqualTo(
                        Instant.parse("2026-12-08T03:00:00Z")
                );

        assertThat(period.toExclusive(timezone))
                .isEqualTo(
                        Instant.parse("2026-12-09T03:00:00Z")
                );
    }

    @Test
    void shouldRejectUnsupportedYear() {

        var date = LocalDate.of(1899, 12, 31);

        assertThatThrownBy(
                () -> new ReportPeriod(date, date)
        ).isInstanceOf(IllegalArgumentException.class);
    }
}
