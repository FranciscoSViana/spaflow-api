package com.spaflow.dashboard.domain.model;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public record OccupancyDashboard(

        OccupancyFilter filter,

        ZoneId timezone,

        Instant generatedAt,

        List<ProfessionalOccupancy> professionals

) {

    public OccupancyDashboard {

        Objects.requireNonNull(filter);

        Objects.requireNonNull(timezone);

        Objects.requireNonNull(generatedAt);

        professionals = List.copyOf(
                Objects.requireNonNull(professionals)
        );

        long distinctProfessionals = professionals
                .stream()
                .map(ProfessionalOccupancy::professionalId)
                .distinct()
                .count();

        if (distinctProfessionals != professionals.size()) {

            throw new IllegalArgumentException(
                    "Profissionais duplicados."
            );
        }

        if (filter.professionalId() != null
                && professionals.stream().anyMatch(
                professional ->
                        !professional.professionalId()
                                .equals(filter.professionalId())
        )) {

            throw new IllegalArgumentException(
                    "Profissional incompatível com o filtro."
            );
        }
    }

    public OccupancyMetrics totals() {

        return professionals.stream()

                .map(ProfessionalOccupancy::metrics)

                .reduce(
                        OccupancyMetrics.empty(),
                        OccupancyMetrics::plus
                );
    }

    public record ProfessionalOccupancy(

            UUID professionalId,

            OccupancyMetrics metrics

    ) {

        public ProfessionalOccupancy {

            Objects.requireNonNull(professionalId);

            Objects.requireNonNull(metrics);
        }
    }
}
