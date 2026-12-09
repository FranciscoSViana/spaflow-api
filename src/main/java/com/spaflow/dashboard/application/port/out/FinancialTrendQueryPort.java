package com.spaflow.dashboard.application.port.out;

import com.spaflow.dashboard.domain.model.DashboardGranularity;
import com.spaflow.financial.domain.model.FinancialTotal;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public interface FinancialTrendQueryPort {

    List<Bucket> summarize(Query query);

    record Query(

            UUID tenantId,

            Instant fromInclusive,

            Instant toExclusive,

            ZoneId timezone,

            DashboardGranularity granularity

    ) {

        public Query {

            Objects.requireNonNull(tenantId);
            Objects.requireNonNull(fromInclusive);
            Objects.requireNonNull(toExclusive);
            Objects.requireNonNull(timezone);
            Objects.requireNonNull(granularity);

            if (!fromInclusive.isBefore(toExclusive)) {

                throw new IllegalArgumentException(
                        "Invalid financial trend query period"
                );
            }
        }
    }

    record Bucket(

            LocalDate start,

            FinancialTotal customerPayments,

            FinancialTotal customerRefunds,

            FinancialTotal expensePayments,

            FinancialTotal expenseReversals

    ) {

        public Bucket {

            Objects.requireNonNull(start);
            Objects.requireNonNull(customerPayments);
            Objects.requireNonNull(customerRefunds);
            Objects.requireNonNull(expensePayments);
            Objects.requireNonNull(expenseReversals);
        }

        public static Bucket empty(LocalDate start) {

            return new Bucket(

                    start,

                    FinancialTotal.ZERO,

                    FinancialTotal.ZERO,

                    FinancialTotal.ZERO,

                    FinancialTotal.ZERO
            );
        }
    }
}
