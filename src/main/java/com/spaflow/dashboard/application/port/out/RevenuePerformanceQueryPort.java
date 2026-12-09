package com.spaflow.dashboard.application.port.out;

import com.spaflow.dashboard.domain.model.RevenueDimension;
import com.spaflow.dashboard.domain.model.RevenuePerformanceItem;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public interface RevenuePerformanceQueryPort {

    List<RevenuePerformanceItem> summarize(Query query);

    record Query(

            UUID tenantId,

            Instant fromInclusive,

            Instant toExclusive,

            RevenueDimension dimension,

            UUID professionalId,

            UUID serviceId

    ) {

        public Query {

            Objects.requireNonNull(tenantId);

            Objects.requireNonNull(fromInclusive);

            Objects.requireNonNull(toExclusive);

            Objects.requireNonNull(dimension);

            if (!fromInclusive.isBefore(toExclusive)) {

                throw new IllegalArgumentException(
                        "Período financeiro inválido."
                );
            }
        }
    }
}
