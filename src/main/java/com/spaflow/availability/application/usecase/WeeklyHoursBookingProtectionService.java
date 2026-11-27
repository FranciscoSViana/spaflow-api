package com.spaflow.availability.application.usecase;

import com.spaflow.availability.application.port.out.AvailabilityRepositoryPort;
import com.spaflow.availability.application.port.out.ProtectedBookingQueryPort;
import com.spaflow.availability.application.port.out.TenantTimezonePort;
import com.spaflow.availability.domain.exception.WeeklyHoursBookingConflictException;
import com.spaflow.availability.domain.model.ProtectedBooking;
import com.spaflow.availability.domain.model.WeeklyHours;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.*;

@Service
public class WeeklyHoursBookingProtectionService {

    private final AvailabilityRepositoryPort availability;

    private final ProtectedBookingQueryPort bookings;

    private final TenantTimezonePort timezonePort;

    private final Clock clock;

    public WeeklyHoursBookingProtectionService(
            AvailabilityRepositoryPort availability,
            ProtectedBookingQueryPort bookings,
            TenantTimezonePort timezonePort,
            Clock clock
    ) {

        this.availability = availability;
        this.bookings = bookings;
        this.timezonePort = timezonePort;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void validateUpdate(
            WeeklyHours current,
            WeeklyHours candidate
    ) {

        Objects.requireNonNull(current);
        Objects.requireNonNull(candidate);

        validateSameIdentity(current, candidate);

        if (current.equals(candidate)) {
            return;
        }

        validateChange(current, candidate);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void validateDeletion(
            WeeklyHours current
    ) {

        Objects.requireNonNull(current);

        validateChange(current, null);
    }

    private void validateChange(
            WeeklyHours current,
            WeeklyHours candidate
    ) {

        UUID tenantId = current.tenantId();

        UUID professionalId = current.professionalId();

        List<ProtectedBooking> activeBookings =
                bookings.findActiveBookings(
                        tenantId,
                        professionalId,
                        clock.instant()
                );

        if (activeBookings.isEmpty()) {
            return;
        }

        ZoneId zone = timezonePort.timezone(tenantId);

        List<WeeklyHours> currentScopeHours =
                availability.hours(
                        tenantId,
                        professionalId
                );

        if (currentScopeHours.stream()
                .noneMatch(current::equals)) {

            throw new IllegalStateException(
                    "O expediente atual não corresponde "
                            + "ao estado persistido."
            );
        }

        List<WeeklyHours> proposedScopeHours =
                simulateChange(
                        currentScopeHours,
                        current,
                        candidate
                );

        Map<UUID, List<WeeklyHours>> professionalCache =
                new HashMap<>();

        List<WeeklyHours> spaHours =
                professionalId == null
                        ? currentScopeHours
                        : availability.hours(
                        tenantId,
                        null
                );

        Set<UUID> affectedBookingIds =
                new LinkedHashSet<>();

        for (ProtectedBooking booking : activeBookings) {

            validateBookingScope(
                    current,
                    booking
            );

            ZonedDateTime occupiedStart =
                    booking.occupiedStart().atZone(zone);

            ZonedDateTime occupiedEnd =
                    booking.occupiedEnd().atZone(zone);

            if (!occupiedStart.toLocalDate()
                    .equals(occupiedEnd.toLocalDate())) {

                continue;
            }

            DayOfWeek bookingDay =
                    occupiedStart.getDayOfWeek();

            if (!bookingDay.equals(current.dayOfWeek())) {
                continue;
            }

            List<WeeklyHours> professionalHours =
                    professionalId != null
                            ? currentScopeHours
                            : professionalCache.computeIfAbsent(
                            booking.professionalId(),
                            id -> availability.hours(
                                    tenantId,
                                    id
                            )
                    );

            boolean previouslyCovered = isCovered(
                    spaHours,
                    professionalHours,
                    occupiedStart,
                    occupiedEnd
            );

            if (!previouslyCovered) {
                continue;
            }

            List<WeeklyHours> proposedSpaHours =
                    professionalId == null
                            ? proposedScopeHours
                            : spaHours;

            List<WeeklyHours> proposedProfessionalHours =
                    professionalId != null
                            ? proposedScopeHours
                            : professionalHours;

            boolean remainsCovered = isCovered(
                    proposedSpaHours,
                    proposedProfessionalHours,
                    occupiedStart,
                    occupiedEnd
            );

            if (!remainsCovered) {

                affectedBookingIds.add(
                        booking.bookingId()
                );
            }
        }

        if (!affectedBookingIds.isEmpty()) {

            throw new WeeklyHoursBookingConflictException(
                    List.copyOf(affectedBookingIds)
            );
        }
    }

    private List<WeeklyHours> simulateChange(
            List<WeeklyHours> currentHours,
            WeeklyHours current,
            WeeklyHours candidate
    ) {

        List<WeeklyHours> proposedHours =
                new ArrayList<>();

        for (WeeklyHours hours : currentHours) {

            if (!hours.id().equals(current.id())) {

                proposedHours.add(hours);
            }
        }

        if (candidate != null) {

            proposedHours.add(candidate);
        }

        return List.copyOf(proposedHours);
    }

    private boolean isCovered(
            List<WeeklyHours> spaHours,
            List<WeeklyHours> professionalHours,
            ZonedDateTime occupiedStart,
            ZonedDateTime occupiedEnd
    ) {

        return containsInterval(
                spaHours,
                occupiedStart,
                occupiedEnd
        ) && containsInterval(
                professionalHours,
                occupiedStart,
                occupiedEnd
        );
    }

    private boolean containsInterval(
            List<WeeklyHours> hours,
            ZonedDateTime occupiedStart,
            ZonedDateTime occupiedEnd
    ) {

        DayOfWeek day = occupiedStart.getDayOfWeek();

        return hours.stream().anyMatch(interval ->

                interval.dayOfWeek().equals(day)

                        && !occupiedStart.toLocalTime()
                        .isBefore(interval.start())

                        && !occupiedEnd.toLocalTime()
                        .isAfter(interval.end())
        );
    }

    private void validateSameIdentity(
            WeeklyHours current,
            WeeklyHours candidate
    ) {

        if (!current.id().equals(candidate.id())

                || !current.tenantId()
                .equals(candidate.tenantId())

                || !Objects.equals(
                current.professionalId(),
                candidate.professionalId()
        )) {

            throw new IllegalArgumentException(
                    "A alteração não pode modificar "
                            + "a identidade ou o escopo do expediente."
            );
        }
    }

    private void validateBookingScope(
            WeeklyHours current,
            ProtectedBooking booking
    ) {

        if (!current.tenantId()
                .equals(booking.tenantId())) {

            throw new IllegalStateException(
                    "Agendamento pertence a outro tenant."
            );
        }

        if (current.professionalId() != null

                && !current.professionalId()
                .equals(booking.professionalId())) {

            throw new IllegalStateException(
                    "Agendamento pertence a outro profissional."
            );
        }
    }
}
