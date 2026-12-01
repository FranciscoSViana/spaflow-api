package com.spaflow.availability.domain.policy;

import com.spaflow.availability.domain.model.WeeklyHours;
import com.spaflow.shared.domain.policy.ScheduleTimePolicy.InstantInterval;
import org.junit.jupiter.api.Test;

import java.time.*;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class WeeklyWorkingWindowPolicyTest {

    private static final ZoneId SAO_PAULO = ZoneId.of("America/Sao_Paulo");

    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");

    private static final ZoneId LORD_HOWE = ZoneId.of("Australia/Lord_Howe");

    private static final LocalDate MONDAY = LocalDate.of(2027, 3, 15);

    private static final LocalDate DST_GAP = LocalDate.of(2027, 3, 14);

    private static final LocalDate DST_OVERLAP = LocalDate.of(2027, 11, 7);

    private final UUID tenantId = UUID.randomUUID();

    private final UUID professionalId = UUID.randomUUID();

    @Test
    void shouldResolveIntersectionBetweenSpaAndProfessional() {

        List<InstantInterval> result = resolve(
                MONDAY,
                SAO_PAULO,
                "08:00",
                "18:00",
                "09:00",
                "17:00"
        );

        assertThat(result).containsExactly(
                interval(
                        "2027-03-15T12:00:00Z",
                        "2027-03-15T20:00:00Z"
                )
        );
    }

    @Test
    void shouldReturnEmptyWhenWindowsDoNotOverlap() {

        assertThat(resolve(
                MONDAY,
                SAO_PAULO,
                "08:00",
                "12:00",
                "13:00",
                "18:00"
        )).isEmpty();
    }

    @Test
    void shouldReturnEmptyWhenWindowsOnlyTouch() {

        assertThat(resolve(
                MONDAY,
                SAO_PAULO,
                "08:00",
                "12:00",
                "12:00",
                "18:00"
        )).isEmpty();
    }

    @Test
    void shouldReturnEmptyWithoutSpaHours() {

        assertThat(
                WeeklyWorkingWindowPolicy.resolveWorkingWindows(
                        MONDAY,
                        SAO_PAULO,
                        List.of(),
                        List.of(professional(
                                MONDAY,
                                "08:00",
                                "18:00"
                        ))
                )
        ).isEmpty();
    }

    @Test
    void shouldReturnEmptyWithoutProfessionalHours() {

        assertThat(
                WeeklyWorkingWindowPolicy.resolveWorkingWindows(
                        MONDAY,
                        SAO_PAULO,
                        List.of(spa(
                                MONDAY,
                                "08:00",
                                "18:00"
                        )),
                        List.of()
                )
        ).isEmpty();
    }

    @Test
    void shouldIgnoreHoursFromAnotherDay() {

        assertThat(
                WeeklyWorkingWindowPolicy.resolveHours(
                        MONDAY,
                        SAO_PAULO,
                        List.of(spa(
                                MONDAY.plusDays(1),
                                "08:00",
                                "18:00"
                        ))
                )
        ).isEmpty();
    }

    @Test
    void shouldPreserveSeparateWorkingWindows() {

        List<InstantInterval> result =
                WeeklyWorkingWindowPolicy.resolveWorkingWindows(
                        MONDAY,
                        SAO_PAULO,
                        List.of(
                                spa(MONDAY, "08:00", "12:00"),
                                spa(MONDAY, "13:00", "18:00")
                        ),
                        List.of(
                                professional(
                                        MONDAY,
                                        "09:00",
                                        "17:00"
                                )
                        )
                );

        assertThat(result).containsExactly(
                interval(
                        "2027-03-15T12:00:00Z",
                        "2027-03-15T15:00:00Z"
                ),
                interval(
                        "2027-03-15T16:00:00Z",
                        "2027-03-15T20:00:00Z"
                )
        );
    }

    @Test
    void shouldCoverExactOccupiedBoundaries() {

        assertThat(covers(
                MONDAY,
                SAO_PAULO,
                "08:00",
                "18:00",
                interval(
                        "2027-03-15T11:00:00Z",
                        "2027-03-15T21:00:00Z"
                )
        )).isTrue();
    }

    @Test
    void shouldRejectOccupiedStartOutsideWindow() {

        assertThat(covers(
                MONDAY,
                SAO_PAULO,
                "08:00",
                "18:00",
                interval(
                        "2027-03-15T10:59:00Z",
                        "2027-03-15T12:00:00Z"
                )
        )).isFalse();
    }

    @Test
    void shouldRejectOccupiedEndOutsideWindow() {

        assertThat(covers(
                MONDAY,
                SAO_PAULO,
                "08:00",
                "18:00",
                interval(
                        "2027-03-15T20:00:00Z",
                        "2027-03-15T21:01:00Z"
                )
        )).isFalse();
    }

    @Test
    void shouldRejectEmptyOccupiedInterval() {

        assertThat(covers(
                MONDAY,
                SAO_PAULO,
                "08:00",
                "18:00",
                interval(
                        "2027-03-15T12:00:00Z",
                        "2027-03-15T12:00:00Z"
                )
        )).isFalse();
    }

    @Test
    void shouldNotMergeAdjacentWindows() {

        List<WeeklyHours> spaHours = List.of(
                spa(MONDAY, "08:00", "12:00"),
                spa(MONDAY, "12:00", "18:00")
        );

        List<WeeklyHours> professionalHours = List.of(
                professional(
                        MONDAY,
                        "08:00",
                        "18:00"
                )
        );

        boolean covered =
                WeeklyWorkingWindowPolicy.covers(
                        MONDAY,
                        SAO_PAULO,
                        spaHours,
                        professionalHours,
                        interval(
                                "2027-03-15T14:30:00Z",
                                "2027-03-15T15:30:00Z"
                        )
                );

        assertThat(covered).isFalse();
    }

    // =====================================================
    // DST GAP
    // =====================================================

    @Test
    void shouldResolveRealDurationAcrossDstGap() {

        List<InstantInterval> result = resolve(
                DST_GAP,
                NEW_YORK,
                "00:00",
                "04:00",
                "00:00",
                "04:00"
        );

        assertThat(result).containsExactly(
                interval(
                        "2027-03-14T05:00:00Z",
                        "2027-03-14T08:00:00Z"
                )
        );

        assertThat(result.getFirst().duration())
                .isEqualTo(Duration.ofHours(3));
    }

    @Test
    void shouldRejectNonexistentOpeningTime() {

        assertThat(resolve(
                DST_GAP,
                NEW_YORK,
                "02:30",
                "05:00",
                "03:00",
                "04:00"
        )).isEmpty();
    }

    @Test
    void shouldRejectNonexistentClosingTime() {

        assertThat(resolve(
                DST_GAP,
                NEW_YORK,
                "00:00",
                "02:30",
                "00:00",
                "01:30"
        )).isEmpty();
    }

    @Test
    void shouldCoverOccupiedIntervalCrossingDstGap() {

        assertThat(covers(
                DST_GAP,
                NEW_YORK,
                "00:00",
                "04:00",
                interval(
                        "2027-03-14T06:30:00Z",
                        "2027-03-14T07:30:00Z"
                )
        )).isTrue();
    }

    // =====================================================
    // DST OVERLAP
    // =====================================================

    @Test
    void shouldResolveRealDurationAcrossDstOverlap() {

        List<InstantInterval> result = resolve(
                DST_OVERLAP,
                NEW_YORK,
                "00:00",
                "03:00",
                "00:00",
                "03:00"
        );

        assertThat(result).containsExactly(
                interval(
                        "2027-11-07T04:00:00Z",
                        "2027-11-07T08:00:00Z"
                )
        );

        assertThat(result.getFirst().duration())
                .isEqualTo(Duration.ofHours(4));
    }

    @Test
    void shouldRejectAmbiguousOpeningTime() {

        assertThat(resolve(
                DST_OVERLAP,
                NEW_YORK,
                "01:30",
                "04:00",
                "02:00",
                "03:00"
        )).isEmpty();
    }

    @Test
    void shouldRejectAmbiguousClosingTime() {

        assertThat(resolve(
                DST_OVERLAP,
                NEW_YORK,
                "00:00",
                "01:30",
                "00:00",
                "00:45"
        )).isEmpty();
    }

    @Test
    void shouldCoverOccupiedIntervalCrossingDstOverlap() {

        assertThat(covers(
                DST_OVERLAP,
                NEW_YORK,
                "00:00",
                "03:00",
                interval(
                        "2027-11-07T04:30:00Z",
                        "2027-11-07T07:30:00Z"
                )
        )).isTrue();
    }

    @Test
    void shouldCoverOccupiedIntervalWithReversedLocalTimes() {

        // 01:45 UTC-04 até 01:15 UTC-05.
        // Apesar do horário local diminuir,
        // o intervalo absoluto possui 30 minutos.

        assertThat(covers(
                DST_OVERLAP,
                NEW_YORK,
                "00:00",
                "03:00",
                interval(
                        "2027-11-07T05:45:00Z",
                        "2027-11-07T06:15:00Z"
                )
        )).isTrue();
    }

    @Test
    void shouldRejectOccupiedIntervalAfterReducedClosingTime() {

        assertThat(covers(
                DST_OVERLAP,
                NEW_YORK,
                "00:00",
                "02:00",
                interval(
                        "2027-11-07T04:30:00Z",
                        "2027-11-07T07:30:00Z"
                )
        )).isFalse();
    }

    // =====================================================
    // TRANSIÇÕES NÃO CONVENCIONAIS
    // =====================================================

    @Test
    void shouldHandleThirtyMinuteDstGap() {

        LocalDate date =
                LocalDate.of(2027, 10, 3);

        List<InstantInterval> result = resolve(
                date,
                LORD_HOWE,
                "00:00",
                "04:00",
                "00:00",
                "04:00"
        );

        assertThat(result).hasSize(1);

        assertThat(result.getFirst().duration())
                .isEqualTo(Duration.ofMinutes(210));
    }

    @Test
    void shouldHandleThirtyMinuteDstOverlap() {

        LocalDate date =
                LocalDate.of(2027, 4, 4);

        List<InstantInterval> result = resolve(
                date,
                LORD_HOWE,
                "00:00",
                "04:00",
                "00:00",
                "04:00"
        );

        assertThat(result).hasSize(1);

        assertThat(result.getFirst().duration())
                .isEqualTo(Duration.ofMinutes(270));
    }

    @Test
    void shouldReturnEmptyForNonexistentCivilDate() {

        LocalDate date =
                LocalDate.of(2011, 12, 30);

        ZoneId apia =
                ZoneId.of("Pacific/Apia");

        assertThat(resolve(
                date,
                apia,
                "08:00",
                "18:00",
                "08:00",
                "18:00"
        )).isEmpty();
    }

    @Test
    void shouldHandleFractionalTimezoneOffset() {

        ZoneId kathmandu =
                ZoneId.of("Asia/Kathmandu");

        assertThat(resolve(
                MONDAY,
                kathmandu,
                "08:00",
                "18:00",
                "09:00",
                "17:00"
        )).containsExactly(
                interval(
                        "2027-03-15T03:15:00Z",
                        "2027-03-15T11:15:00Z"
                )
        );
    }

    // =====================================================
    // SUPORTE
    // =====================================================

    private List<InstantInterval> resolve(
            LocalDate date,
            ZoneId zone,
            String spaStart,
            String spaEnd,
            String professionalStart,
            String professionalEnd
    ) {

        return WeeklyWorkingWindowPolicy.resolveWorkingWindows(
                date,
                zone,
                List.of(spa(
                        date,
                        spaStart,
                        spaEnd
                )),
                List.of(professional(
                        date,
                        professionalStart,
                        professionalEnd
                ))
        );
    }

    private boolean covers(
            LocalDate date,
            ZoneId zone,
            String start,
            String end,
            InstantInterval occupied
    ) {

        return WeeklyWorkingWindowPolicy.covers(
                date,
                zone,
                List.of(spa(date, start, end)),
                List.of(professional(date, start, end)),
                occupied
        );
    }

    private WeeklyHours spa(
            LocalDate date,
            String start,
            String end
    ) {

        return hours(
                null,
                date.getDayOfWeek(),
                start,
                end
        );
    }

    private WeeklyHours professional(
            LocalDate date,
            String start,
            String end
    ) {

        return hours(
                professionalId,
                date.getDayOfWeek(),
                start,
                end
        );
    }

    private WeeklyHours hours(
            UUID professionalId,
            DayOfWeek day,
            String start,
            String end
    ) {

        return new WeeklyHours(
                UUID.randomUUID(),
                tenantId,
                professionalId,
                day,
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
