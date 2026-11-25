package com.spaflow.availability.application.usecase;

import com.spaflow.availability.application.port.out.AvailabilityRepositoryPort;
import com.spaflow.availability.application.port.out.BookingOccupancyPort;
import com.spaflow.availability.application.port.out.TenantTimezonePort;
import com.spaflow.availability.domain.model.AvailableSlot;
import com.spaflow.availability.domain.model.OccupiedInterval;
import com.spaflow.availability.domain.model.TimeBlock;
import com.spaflow.availability.domain.model.WeeklyHours;
import org.springframework.stereotype.Service;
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
            Clock clock, BookingOccupancyPort bookingOccupancyPort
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

        List<OccupiedInterval> occupiedIntervals =
                excludedBookingId == null
                        ? bookingOccupancyPort.findOccupiedIntervals(
                        tenantId,
                        professionalId,
                        dayStart,
                        dayEnd
                )
                        : bookingOccupancyPort.findOccupiedIntervalsExcluding(
                        tenantId,
                        professionalId,
                        dayStart,
                        dayEnd,
                        excludedBookingId
                );

        List<TimeBlock> blocks = repository.blocks(
                tenantId,
                professionalId,
                dayStart,
                dayEnd
        );

        List<AvailableSlot> availableSlots = new ArrayList<>();

        Set<Instant> processedStarts = new HashSet<>();

        int totalMinutes = Math.addExact(
                durationMinutes,
                Math.addExact(
                        bufferBeforeMinutes,
                        bufferAfterMinutes
                )
        );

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

                LocalDateTime windowEnd = date.atTime(closing);

                for (
                        LocalDateTime candidate = date.atTime(opening);
                        !candidate.plusMinutes(totalMinutes)
                                .isAfter(windowEnd);
                        candidate = candidate.plusMinutes(stepMinutes)
                ) {

                    LocalDateTime occupiedEndLocal =
                            candidate.plusMinutes(totalMinutes);

                    List<ZoneOffset> startOffsets =
                            zone.getRules().getValidOffsets(candidate);

                    List<ZoneOffset> endOffsets =
                            zone.getRules().getValidOffsets(
                                    occupiedEndLocal
                            );

                    // Evita horários locais inexistentes ou ambíguos.
                    if (startOffsets.size() != 1
                            || endOffsets.size() != 1) {
                        continue;
                    }

                    ZonedDateTime occupiedStart =
                            candidate.atZone(zone);

                    ZonedDateTime occupiedEnd =
                            occupiedEndLocal.atZone(zone);

                    Instant occupiedStartInstant =
                            occupiedStart.toInstant();

                    Instant occupiedEndInstant =
                            occupiedEnd.toInstant();

                    // Não disponibiliza intervalos já iniciados.
                    if (!occupiedStartInstant.isAfter(now)) {
                        continue;
                    }

                    boolean blocked = blocks.stream().anyMatch(
                            block ->
                                    occupiedStartInstant.isBefore(
                                            block.end()
                                    )
                                            &&
                                            block.start().isBefore(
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

                    ZonedDateTime serviceStart =
                            occupiedStart.plusMinutes(
                                    bufferBeforeMinutes
                            );

                    ZonedDateTime serviceEnd =
                            serviceStart.plusMinutes(
                                    durationMinutes
                            );

                    if (!processedStarts.add(
                            serviceStart.toInstant()
                    )) {
                        continue;
                    }

                    availableSlots.add(
                            new AvailableSlot(
                                    serviceStart.toOffsetDateTime(),
                                    serviceEnd.toOffsetDateTime()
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

    public List<AvailableSlot> execute(
            UUID tenantId,
            UUID professionalId,
            LocalDate date,
            int durationMinutes,
            int bufferBeforeMinutes,
            int bufferAfterMinutes,
            int stepMinutes
    ) {
        return execute(
                tenantId,
                professionalId,
                date,
                durationMinutes,
                bufferBeforeMinutes,
                bufferAfterMinutes,
                stepMinutes,
                null
        );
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
                "Tenant é obrigatório."
        );

        Objects.requireNonNull(
                professionalId,
                "Profissional é obrigatório."
        );

        Objects.requireNonNull(
                date,
                "Data é obrigatória."
        );

        if (durationMinutes < 5 || durationMinutes > 480) {
            throw new IllegalArgumentException(
                    "Duração deve estar entre 5 e 480 minutos."
            );
        }

        if (bufferBeforeMinutes < 0
                || bufferBeforeMinutes > 240) {
            throw new IllegalArgumentException(
                    "Buffer anterior inválido."
            );
        }

        if (bufferAfterMinutes < 0
                || bufferAfterMinutes > 240) {
            throw new IllegalArgumentException(
                    "Buffer posterior inválido."
            );
        }

        if (stepMinutes < 5 || stepMinutes > 120) {
            throw new IllegalArgumentException(
                    "Intervalo entre slots inválido."
            );
        }
    }

    private LocalTime max(LocalTime first, LocalTime second) {
        return first.isAfter(second) ? first : second;
    }

    private LocalTime min(LocalTime first, LocalTime second) {
        return first.isBefore(second) ? first : second;
    }
}
