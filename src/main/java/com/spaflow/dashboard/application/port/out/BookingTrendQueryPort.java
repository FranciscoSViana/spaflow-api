package com.spaflow.dashboard.application.port.out;

import com.spaflow.dashboard.domain.model.BookingStatusSummary;
import com.spaflow.dashboard.domain.model.DashboardGranularity;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public interface BookingTrendQueryPort {

    List<Bucket> summarize(Query query);

    record Query(

            UUID tenantId,

            Instant fromInclusive,

            Instant toExclusive,

            ZoneId timezone,

            DashboardGranularity granularity,

            UUID professionalId,

            UUID serviceId

    ) {

        public Query {

            Objects.requireNonNull(tenantId);

            Objects.requireNonNull(fromInclusive);

            Objects.requireNonNull(toExclusive);

            Objects.requireNonNull(timezone);

            Objects.requireNonNull(granularity);

            if (!fromInclusive.isBefore(toExclusive)) {

                throw new IllegalArgumentException(
                        "Intervalo de consulta inválido."
                );
            }
        }
    }

    record Bucket(

            LocalDate start,

            BookingStatusSummary bookings

    ) {

        public Bucket {

            Objects.requireNonNull(start);

            Objects.requireNonNull(bookings);
        }
    }
}
