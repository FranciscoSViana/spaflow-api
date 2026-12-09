package com.spaflow.dashboard.application.port.out;

import com.spaflow.dashboard.domain.model.BookingDemandItem;
import com.spaflow.dashboard.domain.model.CustomerPerformanceSummary;
import com.spaflow.dashboard.domain.model.PerformanceItem;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public interface PerformanceDashboardQueryPort {

    List<PerformanceItem> summarizeServices(Query query);

    List<PerformanceItem> summarizeProfessionals(Query query);

    CustomerPerformanceSummary summarizeCustomers(Query query);

    List<BookingDemandItem> summarizeDemand(Query query);

    record Query(

            UUID tenantId,

            Instant fromInclusive,

            Instant toExclusive,

            ZoneId timezone,

            UUID professionalId,

            UUID serviceId

    ) {

        public Query {

            Objects.requireNonNull(tenantId);
            Objects.requireNonNull(fromInclusive);
            Objects.requireNonNull(toExclusive);
            Objects.requireNonNull(timezone);

            if (!fromInclusive.isBefore(toExclusive)) {

                throw new IllegalArgumentException(
                        "Invalid performance query period"
                );
            }
        }
    }
}
