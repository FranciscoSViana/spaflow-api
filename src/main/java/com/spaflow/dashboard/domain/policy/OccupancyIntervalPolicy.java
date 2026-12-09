package com.spaflow.dashboard.domain.policy;

import com.spaflow.dashboard.domain.model.OccupancyMetrics;
import com.spaflow.shared.domain.policy.ScheduleTimePolicy.InstantInterval;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

public final class OccupancyIntervalPolicy {

    private OccupancyIntervalPolicy() {
    }

    public static OccupancyMetrics calculate(

            List<InstantInterval> workingWindows,

            List<InstantInterval> blocks,

            List<InstantInterval> reservations,

            List<InstantInterval> completedBookings

    ) {

        List<InstantInterval> gross =
                union(workingWindows);

        List<InstantInterval> blocked =
                intersection(gross, blocks);

        List<InstantInterval> available =
                subtract(gross, blocked);

        List<InstantInterval> completed =
                intersection(
                        available,
                        completedBookings
                );

        List<InstantInterval> reserved =
                subtract(

                        intersection(
                                available,
                                reservations
                        ),

                        completed
                );

        long grossMillis = millis(gross);

        long availableMillis = millis(available);

        return new OccupancyMetrics(

                grossMillis,

                grossMillis - availableMillis,

                millis(reserved),

                millis(completed)
        );
    }

    public static List<InstantInterval> union(
            List<InstantInterval> intervals
    ) {

        Objects.requireNonNull(intervals);

        List<InstantInterval> sorted = intervals.stream()

                .filter(interval -> !interval.isEmpty())

                .sorted(
                        Comparator.comparing(
                                InstantInterval::start
                        ).thenComparing(
                                InstantInterval::end
                        )
                )

                .toList();

        if (sorted.isEmpty()) {

            return List.of();
        }

        List<InstantInterval> result =
                new ArrayList<>();

        InstantInterval current =
                sorted.getFirst();

        for (int i = 1; i < sorted.size(); i++) {

            InstantInterval next =
                    sorted.get(i);

            if (!next.start().isAfter(current.end())) {

                Instant end =
                        next.end().isAfter(current.end())

                                ? next.end()

                                : current.end();

                current = new InstantInterval(
                        current.start(),
                        end
                );

            } else {

                result.add(current);

                current = next;
            }
        }

        result.add(current);

        return List.copyOf(result);
    }

    public static List<InstantInterval> intersection(

            List<InstantInterval> first,

            List<InstantInterval> second

    ) {

        List<InstantInterval> left = union(first);

        List<InstantInterval> right = union(second);

        List<InstantInterval> result =
                new ArrayList<>();

        int i = 0;

        int j = 0;

        while (i < left.size() && j < right.size()) {

            InstantInterval a = left.get(i);

            InstantInterval b = right.get(j);

            a.intersection(b)

                    .filter(interval -> !interval.isEmpty())

                    .ifPresent(result::add);

            int comparison =
                    a.end().compareTo(b.end());

            if (comparison <= 0) {

                i++;
            }

            if (comparison >= 0) {

                j++;
            }
        }

        return List.copyOf(result);
    }

    public static List<InstantInterval> subtract(

            List<InstantInterval> source,

            List<InstantInterval> exclusions

    ) {

        List<InstantInterval> base =
                union(source);

        List<InstantInterval> removed =
                union(exclusions);

        List<InstantInterval> result =
                new ArrayList<>();

        int firstRelevant = 0;

        for (InstantInterval interval : base) {

            Instant cursor = interval.start();

            while (firstRelevant < removed.size()
                    && !removed.get(firstRelevant)
                    .end()
                    .isAfter(cursor)) {

                firstRelevant++;
            }

            for (int i = firstRelevant;
                 i < removed.size();
                 i++) {

                InstantInterval exclusion =
                        removed.get(i);

                if (!exclusion.start()
                        .isBefore(interval.end())) {

                    break;
                }

                if (!exclusion.end().isAfter(cursor)) {

                    continue;
                }

                if (exclusion.start().isAfter(cursor)) {

                    result.add(

                            new InstantInterval(

                                    cursor,

                                    exclusion.start()
                            )
                    );
                }

                if (exclusion.end().isAfter(cursor)) {

                    cursor = exclusion.end();
                }

                if (!cursor.isBefore(interval.end())) {

                    break;
                }
            }

            if (cursor.isBefore(interval.end())) {

                result.add(

                        new InstantInterval(

                                cursor,

                                interval.end()
                        )
                );
            }
        }

        return List.copyOf(result);
    }

    private static long millis(
            List<InstantInterval> intervals
    ) {

        return intervals.stream()

                .mapToLong(
                        interval ->
                                interval.duration().toMillis()
                )

                .reduce(
                        0L,
                        Math::addExact
                );
    }
}
