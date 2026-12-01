
package com.spaflow.availability.application.usecase;

import com.spaflow.availability.application.port.out.AvailabilityRepositoryPort;
import com.spaflow.availability.application.port.out.BookingOccupancyPort;
import com.spaflow.availability.application.port.out.TenantTimezonePort;
import com.spaflow.availability.domain.model.AvailableSlot;
import com.spaflow.availability.domain.model.OccupiedInterval;
import com.spaflow.availability.domain.model.TimeBlock;
import com.spaflow.availability.domain.model.WeeklyHours;
import com.spaflow.shared.domain.policy.ScheduleTimePolicy;
import com.spaflow.shared.domain.policy.ScheduleTimePolicy.BookingIntervals;
import com.spaflow.shared.domain.policy.ScheduleTimePolicy.InstantInterval;
import com.spaflow.shared.domain.policy.ServiceDurationPolicy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;
import java.util.*;

@Service
public class FindAvailableSlotsUseCase {

    private static final int MAX_DAYS_AHEAD = 90;

    private final AvailabilityRepositoryPort repository;
    private final TenantTimezonePort timezonePort;
    private final Clock clock;
    private final BookingOccupancyPort bookingOccupancyPort;

    public FindAvailableSlotsUseCase(
            AvailabilityRepositoryPort repository,
            TenantTimezonePort timezonePort,
            Clock clock,
            BookingOccupancyPort bookingOccupancyPort
    ) {
        this.repository = repository;
        this.timezonePort = timezonePort;
        this.clock = clock;
        this.bookingOccupancyPort = bookingOccupancyPort;
    }

    @Transactional(readOnly = true)
    public List<AvailableSlot> execute(
            UUID tenantId,
            UUID professionalId,
            LocalDate date,
            int durationMinutes,
            int bufferBeforeMinutes,
            int bufferAfterMinutes,
            int stepMinutes,
            UUID excludedBookingId
    ) {

        return findSlots(
                tenantId,
                professionalId,
                date,
                durationMinutes,
                bufferBeforeMinutes,
                bufferAfterMinutes,
                stepMinutes,
                excludedBookingId,
                false
        );
    }

    @Transactional(readOnly = true)
    public List<AvailableSlot> execute(
            UUID tenantId,
            UUID professionalId,
            LocalDate date,
            int durationMinutes,
            int bufferBeforeMinutes,
            int bufferAfterMinutes,
            int stepMinutes
    ) {

        return findSlots(
                tenantId,
                professionalId,
                date,
                durationMinutes,
                bufferBeforeMinutes,
                bufferAfterMinutes,
                stepMinutes,
                null,
                false
        );
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public List<AvailableSlot> executeForWrite(
            UUID tenantId,
            UUID professionalId,
            LocalDate date,
            int durationMinutes,
            int bufferBeforeMinutes,
            int bufferAfterMinutes,
            int stepMinutes,
            UUID excludedBookingId
    ) {

        return findSlots(
                tenantId,
                professionalId,
                date,
                durationMinutes,
                bufferBeforeMinutes,
                bufferAfterMinutes,
                stepMinutes,
                excludedBookingId,
                true
        );
    }

    private List<AvailableSlot> findSlots(
            UUID tenantId,
            UUID professionalId,
            LocalDate date,
            int durationMinutes,
            int bufferBeforeMinutes,
            int bufferAfterMinutes,
            int stepMinutes,
            UUID excludedBookingId,
            boolean physical
    ) {

        validateParameters(
                tenantId,
                professionalId,
                date,
                durationMinutes,
                bufferBeforeMinutes,
                bufferAfterMinutes,
                stepMinutes
        );

        if (!repository.professionalBelongsToTenant(
                tenantId,
                professionalId
        )) {
            throw new IllegalArgumentException(
                    "Profissional não pertence ao tenant."
            );
        }

        ZoneId zone = timezonePort.timezone(tenantId);

        // Uma única referência temporal por execução.
        Instant now = clock.instant();

        LocalDate today = ScheduleTimePolicy.businessDate(
                now,
                zone
        );

        if (date.isBefore(today)
                || date.isAfter(today.plusDays(MAX_DAYS_AHEAD))) {

            throw new IllegalArgumentException(
                    "Data fora do período permitido de consulta."
            );
        }

        InstantInterval dayInterval =
                ScheduleTimePolicy.dayInterval(date, zone);

        // Uma data civil pode não existir em determinado timezone.
        // Não consultar o banco utilizando um intervalo vazio.
        if (dayInterval.isEmpty()) {
            return List.of();
        }

        List<WeeklyHours> spaHours = repository.hours(
                tenantId,
                null,
                date.getDayOfWeek()
        );

        List<WeeklyHours> professionalHours = repository.hours(
                tenantId,
                professionalId,
                date.getDayOfWeek()
        );

        if (spaHours.isEmpty() || professionalHours.isEmpty()) {
            return List.of();
        }

        List<InstantInterval> workingWindows =
                resolveWorkingWindows(
                        date,
                        zone,
                        dayInterval,
                        spaHours,
                        professionalHours
                );

        if (workingWindows.isEmpty()) {
            return List.of();
        }

        List<OccupiedInterval> occupiedIntervals =
                findOccupiedIntervals(
                        tenantId,
                        professionalId,
                        dayInterval,
                        excludedBookingId,
                        physical
                );

        List<TimeBlock> blocks = repository.blocks(
                tenantId,
                professionalId,
                dayInterval.start(),
                dayInterval.end()
        );

        List<AvailableSlot> availableSlots = new ArrayList<>();

        Set<Instant> processedStarts = new HashSet<>();

        for (InstantInterval window : workingWindows) {

            LocalDateTime localWindowStart =
                    window.start()
                            .atZone(zone)
                            .toLocalDateTime();

            LocalDateTime localWindowEnd =
                    window.end()
                            .atZone(zone)
                            .toLocalDateTime();

            LocalDateTime firstCandidate =
                    ScheduleTimePolicy.alignToSlotGrid(
                            localWindowStart,
                            stepMinutes
                    );

            for (
                    LocalDateTime candidate = firstCandidate;
                    candidate.isBefore(localWindowEnd);
                    candidate = candidate.plusMinutes(stepMinutes)
            ) {

                // Nunca disponibilizar um início inexistente
                // ou ambíguo durante uma transição temporal.
                Optional<Instant> resolvedStart =
                        ScheduleTimePolicy.resolveUniqueInstant(
                                candidate,
                                zone
                        );

                if (resolvedStart.isEmpty()) {
                    continue;
                }

                Instant serviceStart = resolvedStart.get();

                BookingIntervals intervals =
                        ScheduleTimePolicy.bookingIntervals(
                                serviceStart,
                                durationMinutes,
                                bufferBeforeMinutes,
                                bufferAfterMinutes
                        );

                InstantInterval occupied = intervals.occupied();

                // Atendimento e buffers devem estar
                // integralmente dentro do expediente.
                if (!window.covers(occupied)) {
                    continue;
                }

                if (!dayInterval.covers(occupied)) {
                    continue;
                }

                // A preparação deve começar no futuro.
                if (!occupied.start().isAfter(now)) {
                    continue;
                }

                if (hasTimeBlockConflict(blocks, occupied)) {
                    continue;
                }

                if (hasBookingConflict(
                        occupiedIntervals,
                        occupied
                )) {
                    continue;
                }

                if (!processedStarts.add(serviceStart)) {
                    continue;
                }

                availableSlots.add(
                        new AvailableSlot(
                                intervals.service()
                                        .start()
                                        .atZone(zone)
                                        .toOffsetDateTime(),

                                intervals.service()
                                        .end()
                                        .atZone(zone)
                                        .toOffsetDateTime()
                        )
                );
            }
        }

        availableSlots.sort(
                Comparator.comparing(
                        slot -> slot.start().toInstant()
                )
        );

        return List.copyOf(availableSlots);
    }

    private List<InstantInterval> resolveWorkingWindows(
            LocalDate date,
            ZoneId zone,
            InstantInterval dayInterval,
            List<WeeklyHours> spaHours,
            List<WeeklyHours> professionalHours
    ) {

        List<InstantInterval> spaWindows =
                resolveHours(date, zone, spaHours);

        List<InstantInterval> professionalWindows =
                resolveHours(date, zone, professionalHours);

        List<InstantInterval> result = new ArrayList<>();

        for (InstantInterval spaWindow : spaWindows) {

            for (InstantInterval professionalWindow
                    : professionalWindows) {

                spaWindow.intersection(professionalWindow)
                        .flatMap(dayInterval::intersection)
                        .ifPresent(result::add);
            }
        }

        return List.copyOf(result);
    }

    private List<InstantInterval> resolveHours(
            LocalDate date,
            ZoneId zone,
            List<WeeklyHours> hours
    ) {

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

    private List<OccupiedInterval> findOccupiedIntervals(
            UUID tenantId,
            UUID professionalId,
            InstantInterval dayInterval,
            UUID excludedBookingId,
            boolean physical
    ) {

        if (physical) {

            return bookingOccupancyPort
                    .findPhysicalOccupiedIntervals(
                            tenantId,
                            professionalId,
                            dayInterval.start(),
                            dayInterval.end(),
                            excludedBookingId
                    );
        }

        if (excludedBookingId == null) {

            return bookingOccupancyPort.findOccupiedIntervals(
                    tenantId,
                    professionalId,
                    dayInterval.start(),
                    dayInterval.end()
            );
        }

        return bookingOccupancyPort
                .findOccupiedIntervalsExcluding(
                        tenantId,
                        professionalId,
                        dayInterval.start(),
                        dayInterval.end(),
                        excludedBookingId
                );
    }

    private boolean hasTimeBlockConflict(
            List<TimeBlock> blocks,
            InstantInterval occupied
    ) {

        return blocks.stream()
                .anyMatch(block ->
                        occupied.overlaps(
                                new InstantInterval(
                                        block.start(),
                                        block.end()
                                )
                        )
                );
    }

    private boolean hasBookingConflict(
            List<OccupiedInterval> occupiedIntervals,
            InstantInterval occupied
    ) {

        return occupiedIntervals.stream()
                .anyMatch(interval ->
                        interval.overlaps(
                                occupied.start(),
                                occupied.end()
                        )
                );
    }

    private void validateParameters(
            UUID tenantId,
            UUID professionalId,
            LocalDate date,
            int durationMinutes,
            int bufferBeforeMinutes,
            int bufferAfterMinutes,
            int stepMinutes
    ) {

        Objects.requireNonNull(
                tenantId,
                "Tenant obrigatório."
        );

        Objects.requireNonNull(
                professionalId,
                "Profissional obrigatório."
        );

        Objects.requireNonNull(
                date,
                "Data obrigatória."
        );

        if (!ServiceDurationPolicy.isValidDuration(
                durationMinutes
        )) {

            throw new IllegalArgumentException(
                    ServiceDurationPolicy.durationValidationMessage()
            );
        }

        if (!ServiceDurationPolicy.isValidBuffer(
                bufferBeforeMinutes
        )) {

            throw new IllegalArgumentException(
                    "Buffer anterior inválido."
            );
        }

        if (!ServiceDurationPolicy.isValidBuffer(
                bufferAfterMinutes
        )) {

            throw new IllegalArgumentException(
                    "Buffer posterior inválido."
            );
        }

        if (!ServiceDurationPolicy.isValidSlotStep(
                stepMinutes
        )) {

            throw new IllegalArgumentException(
                    "Intervalo entre slots inválido."
            );
        }
    }
}
