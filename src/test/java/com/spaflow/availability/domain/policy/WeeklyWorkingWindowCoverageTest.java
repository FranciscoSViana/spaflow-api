package com.spaflow.availability.domain.policy;

import com.spaflow.availability.domain.model.WeeklyHours;
import com.spaflow.availability.domain.policy.WeeklyWorkingWindowPolicy.CoverageStatus;
import com.spaflow.shared.domain.policy.ScheduleTimePolicy.InstantInterval;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class WeeklyWorkingWindowCoverageTest {

    private static final ZoneId NEW_YORK =
            ZoneId.of("America/New_York");

    private static final ZoneId SAO_PAULO =
            ZoneId.of("America/Sao_Paulo");

    private static final LocalDate GAP =
            LocalDate.of(2027, 3, 14);

    private static final LocalDate OVERLAP =
            LocalDate.of(2027, 11, 7);

    private static final LocalDate NORMAL_DATE =
            LocalDate.of(2027, 3, 15);

    private final UUID tenantId = UUID.randomUUID();

    private final UUID professionalId = UUID.randomUUID();

    @Test
    void shouldClassifyNormalCoverage() {

        assertThat(classify(
                NORMAL_DATE,
                SAO_PAULO,
                "08:00",
                "18:00",
                "09:00",
                "17:00",
                "2027-03-15T13:00:00Z",
                "2027-03-15T14:00:00Z"
        )).isEqualTo(CoverageStatus.COVERED);
    }

    @Test
    void shouldClassifyNormalUncoveredBooking() {

        assertThat(classify(
                NORMAL_DATE,
                SAO_PAULO,
                "08:00",
                "18:00",
                "09:00",
                "17:00",
                "2027-03-15T22:00:00Z",
                "2027-03-15T23:00:00Z"
        )).isEqualTo(CoverageStatus.UNCOVERED);
    }

    @Test
    void shouldClassifyNonexistentOpeningAsIndeterminate() {

        assertThat(classify(
                GAP,
                NEW_YORK,
                "02:30",
                "05:00",
                "00:00",
                "05:00",
                "2027-03-14T07:30:00Z",
                "2027-03-14T08:30:00Z"
        )).isEqualTo(CoverageStatus.INDETERMINATE);
    }

    @Test
    void shouldClassifyNonexistentClosingAsIndeterminate() {

        assertThat(classify(
                GAP,
                NEW_YORK,
                "00:00",
                "02:30",
                "00:00",
                "05:00",
                "2027-03-14T06:00:00Z",
                "2027-03-14T06:30:00Z"
        )).isEqualTo(CoverageStatus.INDETERMINATE);
    }

    @Test
    void shouldClassifyAmbiguousOpeningAsIndeterminate() {

        assertThat(classify(
                OVERLAP,
                NEW_YORK,
                "01:30",
                "05:00",
                "00:00",
                "05:00",
                "2027-11-07T07:00:00Z",
                "2027-11-07T08:00:00Z"
        )).isEqualTo(CoverageStatus.INDETERMINATE);
    }

    @Test
    void shouldClassifyAmbiguousClosingAsIndeterminate() {

        assertThat(classify(
                OVERLAP,
                NEW_YORK,
                "00:00",
                "05:00",
                "00:00",
                "01:30",
                "2027-11-07T04:15:00Z",
                "2027-11-07T04:45:00Z"
        )).isEqualTo(CoverageStatus.INDETERMINATE);
    }

    @Test
    void shouldCoverBookingAcrossDstGap() {

        assertThat(classify(
                GAP,
                NEW_YORK,
                "00:00",
                "04:00",
                "00:00",
                "04:00",
                "2027-03-14T06:30:00Z",
                "2027-03-14T07:30:00Z"
        )).isEqualTo(CoverageStatus.COVERED);
    }

    @Test
    void shouldCoverReversedLocalTimes() {

        assertThat(classify(
                OVERLAP,
                NEW_YORK,
                "00:00",
                "03:00",
                "00:00",
                "03:00",
                "2027-11-07T05:45:00Z",
                "2027-11-07T06:15:00Z"
        )).isEqualTo(CoverageStatus.COVERED);
    }

    @Test
    void shouldPreferValidAlternativeWindow() {

        CoverageStatus result =
                WeeklyWorkingWindowPolicy.classifyCoverage(
                        OVERLAP,
                        NEW_YORK,
                        List.of(
                                hours(
                                        null,
                                        OVERLAP,
                                        "00:00",
                                        "01:30"
                                ),
                                hours(
                                        null,
                                        OVERLAP,
                                        "02:00",
                                        "05:00"
                                )
                        ),
                        List.of(
                                hours(
                                        professionalId,
                                        OVERLAP,
                                        "00:00",
                                        "05:00"
                                )
                        ),
                        interval(
                                "2027-11-07T07:00:00Z",
                                "2027-11-07T08:00:00Z"
                        )
                );

        assertThat(result)
                .isEqualTo(CoverageStatus.COVERED);
    }

    @Test
    void shouldRemainUncoveredWhenOtherScopeHasNoCoverage() {

        assertThat(classify(
                OVERLAP,
                NEW_YORK,
                "01:30",
                "05:00",
                "10:00",
                "18:00",
                "2027-11-07T07:00:00Z",
                "2027-11-07T08:00:00Z"
        )).isEqualTo(CoverageStatus.UNCOVERED);
    }

    @Test
    void shouldNotMergeAdjacentWindows() {

        CoverageStatus result =
                WeeklyWorkingWindowPolicy.classifyCoverage(
                        NORMAL_DATE,
                        SAO_PAULO,
                        List.of(
                                hours(
                                        null,
                                        NORMAL_DATE,
                                        "08:00",
                                        "12:00"
                                ),
                                hours(
                                        null,
                                        NORMAL_DATE,
                                        "12:00",
                                        "18:00"
                                )
                        ),
                        List.of(
                                hours(
                                        professionalId,
                                        NORMAL_DATE,
                                        "08:00",
                                        "18:00"
                                )
                        ),
                        interval(
                                "2027-03-15T14:30:00Z",
                                "2027-03-15T15:30:00Z"
                        )
                );

        assertThat(result)
                .isEqualTo(CoverageStatus.UNCOVERED);
    }

    @Test
    void shouldRejectOccupiedIntervalOutsideBusinessDay() {

        assertThat(classify(
                NORMAL_DATE,
                SAO_PAULO,
                "00:00",
                "23:59",
                "00:00",
                "23:59",
                "2027-03-16T02:30:00Z",
                "2027-03-16T03:30:00Z"
        )).isEqualTo(CoverageStatus.UNCOVERED);
    }

    @Test
    void shouldClassifyEmptyIntervalAsUncovered() {

        assertThat(classify(
                NORMAL_DATE,
                SAO_PAULO,
                "08:00",
                "18:00",
                "08:00",
                "18:00",
                "2027-03-15T13:00:00Z",
                "2027-03-15T13:00:00Z"
        )).isEqualTo(CoverageStatus.UNCOVERED);
    }

    @Test
    void shouldClassifyNonexistentCivilDateAsUncovered() {

        LocalDate date = LocalDate.of(2011, 12, 30);

        assertThat(classify(
                date,
                ZoneId.of("Pacific/Apia"),
                "08:00",
                "18:00",
                "08:00",
                "18:00",
                "2011-12-30T12:00:00Z",
                "2011-12-30T13:00:00Z"
        )).isEqualTo(CoverageStatus.UNCOVERED);
    }

    @Test
    void shouldHandleThirtyMinuteDstOverlap() {

        assertThat(classify(
                LocalDate.of(2027, 4, 4),
                ZoneId.of("Australia/Lord_Howe"),
                "00:00",
                "04:00",
                "00:00",
                "04:00",
                "2027-04-03T14:45:00Z",
                "2027-04-03T15:15:00Z"
        )).isEqualTo(CoverageStatus.COVERED);
    }

    // =====================================================
    // SUPORTE
    // =====================================================

    private CoverageStatus classify(
            LocalDate date,
            ZoneId zone,
            String spaStart,
            String spaEnd,
            String professionalStart,
            String professionalEnd,
            String occupiedStart,
            String occupiedEnd
    ) {

        return WeeklyWorkingWindowPolicy.classifyCoverage(
                date,
                zone,
                List.of(
                        hours(
                                null,
                                date,
                                spaStart,
                                spaEnd
                        )
                ),
                List.of(
                        hours(
                                professionalId,
                                date,
                                professionalStart,
                                professionalEnd
                        )
                ),
                interval(occupiedStart, occupiedEnd)
        );
    }

    private WeeklyHours hours(
            UUID professional,
            LocalDate date,
            String start,
            String end
    ) {

        return new WeeklyHours(
                UUID.randomUUID(),
                tenantId,
                professional,
                date.getDayOfWeek(),
                LocalTime.parse(start),
                LocalTime.parse(end)
        );
    }

    private InstantInterval interval(
            String start,
            String end
    ) {

        return new InstantInterval(
                Instant.parse(start),
                Instant.parse(end)
        );
    }
}
