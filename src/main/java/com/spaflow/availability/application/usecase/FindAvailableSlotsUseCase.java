package com.spaflow.availability.application.usecase;

import com.spaflow.availability.application.port.out.AvailabilityRepositoryPort;
import com.spaflow.availability.application.port.out.BookingOccupancyPort;
import com.spaflow.availability.application.port.out.TenantTimezonePort;
import com.spaflow.availability.domain.model.AvailableSlot;
import com.spaflow.availability.domain.model.OccupiedInterval;
import com.spaflow.availability.domain.model.TimeBlock;
import com.spaflow.availability.domain.model.WeeklyHours;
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

        LocalDate today = LocalDate.now(clock.withZone(zone));

        if (date.isBefore(today)
                || date.isAfter(today.plusDays(MAX_DAYS_AHEAD))) {

            throw new IllegalArgumentException(
                    "Data fora do período permitido de consulta."
            );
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

        Instant dayStart = date.atStartOfDay(zone).toInstant();

        Instant dayEnd = date.plusDays(1)
                .atStartOfDay(zone)
                .toInstant();

        List<OccupiedInterval> occupiedIntervals;

        if (physical) {

            occupiedIntervals =
                    bookingOccupancyPort.findPhysicalOccupiedIntervals(
                            tenantId,
                            professionalId,
                            dayStart,
                            dayEnd,
                            excludedBookingId
                    );

        } else if (excludedBookingId == null) {

            occupiedIntervals =
                    bookingOccupancyPort.findOccupiedIntervals(
                            tenantId,
                            professionalId,
                            dayStart,
                            dayEnd
                    );

        } else {

            occupiedIntervals =
                    bookingOccupancyPort.findOccupiedIntervalsExcluding(
                            tenantId,
                            professionalId,
                            dayStart,
                            dayEnd,
                            excludedBookingId
                    );
        }

        List<TimeBlock> blocks = repository.blocks(
                tenantId,
                professionalId,
                dayStart,
                dayEnd
        );

        List<AvailableSlot> availableSlots = new ArrayList<>();

        Set<Instant> processedStarts = new HashSet<>();

        Instant now = clock.instant();

        for (WeeklyHours spa : spaHours) {

            for (WeeklyHours professional : professionalHours) {

                LocalTime opening = max(
                        spa.start(),
                        professional.start()
                );

                LocalTime closing = min(
                        spa.end(),
                        professional.end()
                );

                if (!opening.isBefore(closing)) {
                    continue;
                }

                LocalDateTime windowStart = date.atTime(opening);
                LocalDateTime windowEnd = date.atTime(closing);

                if (zone.getRules()
                        .getValidOffsets(windowStart).size() != 1
                        || zone.getRules()
                        .getValidOffsets(windowEnd).size() != 1) {
                    continue;
                }

                Instant windowStartInstant = windowStart
                        .atZone(zone)
                        .toInstant();

                Instant windowEndInstant = windowEnd
                        .atZone(zone)
                        .toInstant();

                LocalDateTime earliestServiceStart =
                        windowStart.plusMinutes(
                                bufferBeforeMinutes
                        );

                // Alinhar o início do atendimento à grade.
                LocalDateTime firstCandidate = alignToSlotGrid(
                        earliestServiceStart,
                        stepMinutes
                );

                for (
                        LocalDateTime candidate = firstCandidate;
                        candidate.isBefore(windowEnd);
                        candidate = candidate.plusMinutes(stepMinutes)
                ) {

                    // Evitar horários inexistentes ou ambíguos
                    // em transições de fuso horário.
                    if (zone.getRules()
                            .getValidOffsets(candidate).size() != 1) {
                        continue;
                    }

                    Instant serviceStartInstant = candidate
                            .atZone(zone)
                            .toInstant();

                    Instant serviceEndInstant = serviceStartInstant
                            .plusSeconds(durationMinutes * 60L);

                    Instant occupiedStartInstant = serviceStartInstant
                            .minusSeconds(bufferBeforeMinutes * 60L);

                    Instant occupiedEndInstant = serviceEndInstant
                            .plusSeconds(bufferAfterMinutes * 60L);

                    if (occupiedStartInstant.isBefore(
                            windowStartInstant
                    ) || occupiedEndInstant.isAfter(
                            windowEndInstant
                    )) {
                        continue;
                    }

                    // Não permitir que a preparação do
                    // atendimento comece no passado.
                    if (!occupiedStartInstant.isAfter(now)) {
                        continue;
                    }

                    boolean blocked = blocks.stream().anyMatch(
                            block ->
                                    occupiedStartInstant.isBefore(
                                            block.end()
                                    )
                                            && block.start().isBefore(
                                            occupiedEndInstant
                                    )
                    );

                    if (blocked) {
                        continue;
                    }

                    boolean bookingConflict = hasBookingConflict(
                            occupiedIntervals,
                            occupiedStartInstant,
                            occupiedEndInstant
                    );

                    if (bookingConflict) {
                        continue;
                    }

                    // Evitar slots duplicados quando existirem
                    // múltiplas janelas de funcionamento.
                    if (!processedStarts.add(serviceStartInstant)) {
                        continue;
                    }

                    availableSlots.add(
                            new AvailableSlot(
                                    serviceStartInstant
                                            .atZone(zone)
                                            .toOffsetDateTime(),
                                    serviceEndInstant
                                            .atZone(zone)
                                            .toOffsetDateTime()
                            )
                    );
                }
            }
        }

        availableSlots.sort(
                Comparator.comparing(AvailableSlot::start)
        );

        return List.copyOf(availableSlots);
    }

    private boolean hasBookingConflict(
            List<OccupiedInterval> occupiedIntervals,
            Instant candidateOccupiedStart,
            Instant candidateOccupiedEnd
    ) {

        return occupiedIntervals.stream()
                .anyMatch(interval -> interval.overlaps(
                        candidateOccupiedStart,
                        candidateOccupiedEnd
                ));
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

    private LocalTime max(
            LocalTime first,
            LocalTime second
    ) {
        return first.isAfter(second) ? first : second;
    }

    private LocalTime min(
            LocalTime first,
            LocalTime second
    ) {
        return first.isBefore(second) ? first : second;
    }

    private LocalDateTime alignToSlotGrid(
            LocalDateTime candidate,
            int stepMinutes
    ) {

        LocalDateTime dayStart = candidate
                .toLocalDate()
                .atStartOfDay();

        long elapsedNanos = Duration.between(
                dayStart,
                candidate
        ).toNanos();

        long stepNanos = Duration.ofMinutes(
                stepMinutes
        ).toNanos();

        long remainder = elapsedNanos % stepNanos;

        if (remainder == 0) {
            return candidate;
        }

        return candidate.plusNanos(
                stepNanos - remainder
        );
    }
}
