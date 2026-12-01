package com.spaflow.availability.application.usecase;

import com.spaflow.availability.application.port.out.AvailabilityRepositoryPort;
import com.spaflow.availability.application.port.out.ProtectedBookingQueryPort;
import com.spaflow.availability.application.port.out.TenantTimezonePort;
import com.spaflow.availability.domain.exception.WeeklyHoursBookingConflictException;
import com.spaflow.availability.domain.model.ProtectedBooking;
import com.spaflow.availability.domain.model.WeeklyHours;
import com.spaflow.availability.domain.policy.WeeklyWorkingWindowPolicy;
import com.spaflow.availability.domain.policy.WeeklyWorkingWindowPolicy.CoverageStatus;
import com.spaflow.shared.domain.policy.ScheduleTimePolicy;
import com.spaflow.shared.domain.policy.ScheduleTimePolicy.InstantInterval;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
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

            InstantInterval occupied =
                    new InstantInterval(
                            booking.occupiedStart(),
                            booking.occupiedEnd()
                    );

            LocalDate bookingDate =
                    ScheduleTimePolicy.businessDate(
                            occupied.start(),
                            zone
                    );

            if (!isAffectedDay(
                    bookingDate,
                    current,
                    candidate
            )) {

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

            CoverageStatus previousCoverage =
                    WeeklyWorkingWindowPolicy.classifyCoverage(
                            bookingDate,
                            zone,
                            spaHours,
                            professionalHours,
                            occupied
                    );

            List<WeeklyHours> proposedSpaHours =
                    professionalId == null
                            ? proposedScopeHours
                            : spaHours;

            List<WeeklyHours> proposedProfessionalHours =
                    professionalId != null
                            ? proposedScopeHours
                            : professionalHours;

            CoverageStatus proposedCoverage =
                    WeeklyWorkingWindowPolicy.classifyCoverage(
                            bookingDate,
                            zone,
                            proposedSpaHours,
                            proposedProfessionalHours,
                            occupied
                    );

            if (mustRejectChange(
                    previousCoverage,
                    proposedCoverage
            )) {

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

    private boolean isAffectedDay(
            LocalDate bookingDate,
            WeeklyHours current,
            WeeklyHours candidate
    ) {

        if (bookingDate.getDayOfWeek()
                .equals(current.dayOfWeek())) {

            return true;
        }

        return candidate != null
                && bookingDate.getDayOfWeek()
                .equals(candidate.dayOfWeek());
    }

    private boolean mustRejectChange(
            CoverageStatus previous,
            CoverageStatus proposed
    ) {

        // Uma alteração que estabelece cobertura válida
        // pode corrigir uma inconsistência anterior.
        if (proposed == CoverageStatus.COVERED) {

            return false;
        }

        // Nunca permitir que um agendamento coberto
        // perca a cobertura.
        if (previous == CoverageStatus.COVERED) {

            return true;
        }

        // Fail closed: não aceitar alterações que
        // mantenham ou introduzam indeterminação.
        if (previous == CoverageStatus.INDETERMINATE
                || proposed == CoverageStatus.INDETERMINATE) {

            return true;
        }

        // Preserva a regra existente para agendamentos
        // anteriormente descobertos.
        return false;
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
