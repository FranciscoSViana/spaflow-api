package com.spaflow.dashboard.application.service;

import com.spaflow.availability.domain.model.WeeklyHours;
import com.spaflow.availability.domain.policy.WeeklyWorkingWindowPolicy;
import com.spaflow.dashboard.application.port.in.OccupancyDashboardUseCase;
import com.spaflow.dashboard.application.port.out.DashboardTenantQueryPort;
import com.spaflow.dashboard.application.port.out.OccupancyDashboardQueryPort;
import com.spaflow.dashboard.domain.model.OccupancyDashboard;
import com.spaflow.dashboard.domain.model.OccupancyFilter;
import com.spaflow.dashboard.domain.model.OccupancyMetrics;
import com.spaflow.dashboard.domain.policy.OccupancyIntervalPolicy;
import com.spaflow.shared.application.port.out.DatabaseTimePort;
import com.spaflow.shared.domain.policy.ScheduleTimePolicy;
import com.spaflow.shared.domain.policy.ScheduleTimePolicy.InstantInterval;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

@Service
@Transactional(
        readOnly = true,
        isolation = Isolation.REPEATABLE_READ
)
public class OccupancyDashboardApplicationService implements OccupancyDashboardUseCase {

    private static final int MAX_DAYS_AHEAD = 90;

    private final DashboardTenantQueryPort tenants;

    private final OccupancyDashboardQueryPort queries;

    private final DatabaseTimePort databaseTime;

    public OccupancyDashboardApplicationService(

            DashboardTenantQueryPort tenants,

            OccupancyDashboardQueryPort queries,

            DatabaseTimePort databaseTime

    ) {

        this.tenants =
                Objects.requireNonNull(tenants);

        this.queries =
                Objects.requireNonNull(queries);

        this.databaseTime =
                Objects.requireNonNull(databaseTime);
    }

    @Override
    public OccupancyDashboard summarize(

            UUID tenantId,

            OccupancyFilter filter

    ) {

        Objects.requireNonNull(tenantId);

        Objects.requireNonNull(filter);

        ZoneId timezone = tenants

                .findTimezone(tenantId)

                .orElseThrow(
                        DashboardTenantUnavailableException::new
                );

        Instant referenceTime =
                databaseTime.now();

        LocalDate today =
                ScheduleTimePolicy.businessDate(
                        referenceTime,
                        timezone
                );

        validatePeriod(
                filter,
                today
        );

        Instant fromInclusive =
                filter.period().fromInclusive(timezone);

        Instant toExclusive =
                filter.period().toExclusive(timezone);

        if (fromInclusive.equals(toExclusive)) {

            return new OccupancyDashboard(

                    filter,

                    timezone,

                    referenceTime,

                    List.of()
            );
        }

        var snapshot = queries.load(

                new OccupancyDashboardQueryPort.Query(

                        tenantId,

                        filter.professionalId(),

                        fromInclusive,

                        toExclusive,

                        referenceTime
                )
        );

        List<WeeklyHours> spaHours =
                new ArrayList<>();

        Map<UUID, List<WeeklyHours>> professionalHours =
                new HashMap<>();

        for (WeeklyHours hours : snapshot.weeklyHours()) {

            if (!tenantId.equals(hours.tenantId())) {

                throw new IllegalStateException(
                        "Expediente incompatível com o tenant."
                );
            }

            if (hours.professionalId() == null) {

                spaHours.add(hours);

            } else {

                professionalHours

                        .computeIfAbsent(
                                hours.professionalId(),
                                ignored -> new ArrayList<>()
                        )

                        .add(hours);
            }
        }

        List<InstantInterval> globalBlocks =
                new ArrayList<>();

        Map<UUID, List<InstantInterval>> individualBlocks =
                new HashMap<>();

        for (var block : snapshot.blocks()) {

            if (block.professionalId() == null) {

                globalBlocks.add(block.interval());

            } else {

                addInterval(

                        individualBlocks,

                        block.professionalId(),

                        block.interval()
                );
            }
        }

        Map<UUID, List<InstantInterval>> reservations =
                new HashMap<>();

        Map<UUID, List<InstantInterval>> completed =
                new HashMap<>();

        for (var booking : snapshot.bookings()) {

            addInterval(

                    booking.completed()
                            ? completed
                            : reservations,

                    booking.professionalId(),

                    booking.interval()
            );
        }

        List<OccupancyDashboard.ProfessionalOccupancy> result =
                new ArrayList<>();

        for (UUID professionalId : snapshot.professionals()) {

            List<InstantInterval> windows =
                    new ArrayList<>();

            List<WeeklyHours> hours =
                    professionalHours.getOrDefault(

                            professionalId,

                            List.of()
                    );

            LocalDate date =
                    filter.period().from();

            while (!date.isAfter(filter.period().to())) {

                windows.addAll(

                        WeeklyWorkingWindowPolicy
                                .resolveWorkingWindows(

                                        date,

                                        timezone,

                                        spaHours,

                                        hours
                                )
                );

                date = date.plusDays(1);
            }

            List<InstantInterval> blocks =
                    new ArrayList<>(globalBlocks);

            blocks.addAll(

                    individualBlocks.getOrDefault(

                            professionalId,

                            List.of()
                    )
            );

            OccupancyMetrics metrics =
                    OccupancyIntervalPolicy.calculate(

                            windows,

                            blocks,

                            reservations.getOrDefault(

                                    professionalId,

                                    List.of()
                            ),

                            completed.getOrDefault(

                                    professionalId,

                                    List.of()
                            )
                    );

            result.add(

                    new OccupancyDashboard
                            .ProfessionalOccupancy(

                            professionalId,

                            metrics
                    )
            );
        }

        return new OccupancyDashboard(

                filter,

                timezone,

                referenceTime,

                result
        );
    }

    private void validatePeriod(

            OccupancyFilter filter,

            LocalDate today

    ) {

        if (filter.period().from().isBefore(today)) {

            throw new IllegalArgumentException(
                    "A capacidade projetada não permite datas passadas."
            );
        }

        if (filter.period().to()
                .isAfter(today.plusDays(MAX_DAYS_AHEAD))) {

            throw new IllegalArgumentException(
                    "A capacidade projetada permite até 90 dias futuros."
            );
        }
    }

    private void addInterval(

            Map<UUID, List<InstantInterval>> target,

            UUID professionalId,

            InstantInterval interval

    ) {

        target.computeIfAbsent(

                professionalId,

                ignored -> new ArrayList<>()

        ).add(interval);
    }
}
