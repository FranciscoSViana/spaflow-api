package com.spaflow.availability.domain.policy;

import com.spaflow.availability.domain.model.WeeklyHours;
import com.spaflow.shared.domain.policy.ScheduleTimePolicy;
import com.spaflow.shared.domain.policy.ScheduleTimePolicy.InstantInterval;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

public final class WeeklyWorkingWindowPolicy {

    public enum CoverageStatus {
        COVERED,
        UNCOVERED,
        INDETERMINATE
    }

    private WeeklyWorkingWindowPolicy() {
    }

    public static List<InstantInterval> resolveWorkingWindows(
            LocalDate date,
            ZoneId zone,
            List<WeeklyHours> spaHours,
            List<WeeklyHours> professionalHours
    ) {

        Objects.requireNonNull(date);
        Objects.requireNonNull(zone);
        Objects.requireNonNull(spaHours);
        Objects.requireNonNull(professionalHours);

        InstantInterval dayInterval =
                ScheduleTimePolicy.dayInterval(date, zone);

        if (dayInterval.isEmpty()) {
            return List.of();
        }

        if (spaHours.isEmpty()
                || professionalHours.isEmpty()) {

            return List.of();
        }

        List<InstantInterval> spaWindows =
                resolveHours(date, zone, spaHours);

        List<InstantInterval> professionalWindows =
                resolveHours(date, zone, professionalHours);

        List<InstantInterval> result =
                new ArrayList<>();

        for (InstantInterval spaWindow : spaWindows) {

            for (InstantInterval professionalWindow
                    : professionalWindows) {

                spaWindow
                        .intersection(professionalWindow)
                        .flatMap(dayInterval::intersection)
                        .ifPresent(result::add);
            }
        }

        return List.copyOf(result);
    }

    public static List<InstantInterval> resolveHours(
            LocalDate date,
            ZoneId zone,
            List<WeeklyHours> hours
    ) {

        Objects.requireNonNull(date);
        Objects.requireNonNull(zone);
        Objects.requireNonNull(hours);

        return hours.stream()

                .filter(interval ->
                        interval.dayOfWeek().equals(
                                date.getDayOfWeek()
                        )
                )

                .map(interval ->
                        ScheduleTimePolicy.resolveWorkingWindow(
                                date,
                                interval.start(),
                                interval.end(),
                                zone
                        )
                )

                .flatMap(Optional::stream)

                .toList();
    }

    public static boolean covers(
            LocalDate date,
            ZoneId zone,
            List<WeeklyHours> spaHours,
            List<WeeklyHours> professionalHours,
            InstantInterval occupied
    ) {

        Objects.requireNonNull(occupied);

        if (occupied.isEmpty()) {
            return false;
        }

        return resolveWorkingWindows(
                date,
                zone,
                spaHours,
                professionalHours
        ).stream().anyMatch(
                window -> window.covers(occupied)
        );
    }

    // =====================================================
    // CLASSIFICAÇÃO DA COBERTURA
    // =====================================================

    public static CoverageStatus classifyCoverage(
            LocalDate date,
            ZoneId zone,
            List<WeeklyHours> spaHours,
            List<WeeklyHours> professionalHours,
            InstantInterval occupied
    ) {

        Objects.requireNonNull(date);
        Objects.requireNonNull(zone);
        Objects.requireNonNull(spaHours);
        Objects.requireNonNull(professionalHours);
        Objects.requireNonNull(occupied);

        if (occupied.isEmpty()) {
            return CoverageStatus.UNCOVERED;
        }

        InstantInterval dayInterval =
                ScheduleTimePolicy.dayInterval(date, zone);

        if (dayInterval.isEmpty()
                || !dayInterval.covers(occupied)) {

            return CoverageStatus.UNCOVERED;
        }

        CoverageStatus spaCoverage =
                classifyScopeCoverage(
                        date,
                        zone,
                        spaHours,
                        occupied
                );

        CoverageStatus professionalCoverage =
                classifyScopeCoverage(
                        date,
                        zone,
                        professionalHours,
                        occupied
                );

        if (spaCoverage == CoverageStatus.UNCOVERED
                || professionalCoverage
                == CoverageStatus.UNCOVERED) {

            return CoverageStatus.UNCOVERED;
        }

        if (spaCoverage == CoverageStatus.COVERED
                && professionalCoverage
                == CoverageStatus.COVERED) {

            return CoverageStatus.COVERED;
        }

        return CoverageStatus.INDETERMINATE;
    }

    private static CoverageStatus classifyScopeCoverage(
            LocalDate date,
            ZoneId zone,
            List<WeeklyHours> hours,
            InstantInterval occupied
    ) {

        boolean indeterminate = false;

        for (WeeklyHours interval : hours) {

            if (!interval.dayOfWeek()
                    .equals(date.getDayOfWeek())) {

                continue;
            }

            Optional<InstantInterval> resolved =
                    ScheduleTimePolicy.resolveWorkingWindow(
                            date,
                            interval.start(),
                            interval.end(),
                            zone
                    );

            if (resolved.isEmpty()) {

                indeterminate = true;

                continue;
            }

            if (resolved.get().covers(occupied)) {

                return CoverageStatus.COVERED;
            }
        }

        return indeterminate
                ? CoverageStatus.INDETERMINATE
                : CoverageStatus.UNCOVERED;
    }
}
