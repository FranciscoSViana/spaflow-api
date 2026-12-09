package com.spaflow.dashboard.application.port.out;

import com.spaflow.availability.domain.model.WeeklyHours;
import com.spaflow.shared.domain.policy.ScheduleTimePolicy.InstantInterval;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public interface OccupancyDashboardQueryPort {

    Snapshot load(Query query);

    record Query(

            UUID tenantId,

            UUID professionalId,

            Instant fromInclusive,

            Instant toExclusive,

            Instant referenceTime

    ) {

        public Query {

            Objects.requireNonNull(tenantId);

            Objects.requireNonNull(fromInclusive);

            Objects.requireNonNull(toExclusive);

            Objects.requireNonNull(referenceTime);

            if (!fromInclusive.isBefore(toExclusive)) {

                throw new IllegalArgumentException(
                        "Intervalo de ocupação inválido."
                );
            }
        }
    }

    record Snapshot(

            List<UUID> professionals,

            List<WeeklyHours> weeklyHours,

            List<ScopedInterval> blocks,

            List<BookingInterval> bookings

    ) {

        public Snapshot {

            professionals = List.copyOf(professionals);

            weeklyHours = List.copyOf(weeklyHours);

            blocks = List.copyOf(blocks);

            bookings = List.copyOf(bookings);
        }
    }

    record ScopedInterval(

            UUID professionalId,

            InstantInterval interval

    ) {

        public ScopedInterval {

            Objects.requireNonNull(interval);

            if (interval.isEmpty()) {

                throw new IllegalArgumentException(
                        "Bloqueio vazio."
                );
            }
        }
    }

    record BookingInterval(

            UUID professionalId,

            InstantInterval interval,

            boolean completed

    ) {

        public BookingInterval {

            Objects.requireNonNull(professionalId);

            Objects.requireNonNull(interval);

            if (interval.isEmpty()) {

                throw new IllegalArgumentException(
                        "Ocupação vazia."
                );
            }
        }
    }
}
