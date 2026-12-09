package com.spaflow.dashboard.application.port.out;

import com.spaflow.dashboard.domain.model.BookingStatusSummary;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public interface OperationalDashboardQueryPort {

    Summary summarize(Query query);

    record Query(

            UUID tenantId,

            Instant fromInclusive,

            Instant toExclusive,

            Instant referenceTime,

            UUID professionalId,

            UUID serviceId

    ) {

        public Query {

            Objects.requireNonNull(tenantId);

            Objects.requireNonNull(fromInclusive);

            Objects.requireNonNull(toExclusive);

            Objects.requireNonNull(referenceTime);

            if (!fromInclusive.isBefore(toExclusive)) {

                throw new IllegalArgumentException(
                        "Intervalo de consulta inválido."
                );
            }
        }
    }

    record Summary(

            BookingStatusSummary bookings,

            long upcomingBookings

    ) {

        public Summary {

            Objects.requireNonNull(bookings);

            if (upcomingBookings < 0
                    || upcomingBookings > bookings.confirmed()) {

                throw new IllegalArgumentException(
                        "Quantidade de próximos agendamentos inválida."
                );
            }
        }
    }
}
