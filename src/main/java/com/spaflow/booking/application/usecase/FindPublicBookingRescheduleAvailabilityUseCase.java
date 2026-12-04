package com.spaflow.booking.application.usecase;

import com.spaflow.availability.application.port.out.TenantTimezonePort;
import com.spaflow.availability.application.usecase.FindAvailableSlotsUseCase;
import com.spaflow.availability.domain.model.AvailableSlot;
import com.spaflow.booking.application.port.out.BookingPolicyRepositoryPort;
import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.application.port.out.BookingRescheduleHistoryRepositoryPort;
import com.spaflow.booking.domain.exception.BookingConflictException;
import com.spaflow.booking.domain.exception.BookingNotFoundException;
import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.domain.model.BookingPolicy;
import com.spaflow.booking.domain.service.BookingRescheduleValidator;
import com.spaflow.shared.domain.policy.ServiceDurationPolicy;
import com.spaflow.tenant.application.usecase.FindPublicTenantUseCase;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class FindPublicBookingRescheduleAvailabilityUseCase {

    private static final int MAX_QUERY_DAYS = 7;

    private static final int MAX_DAYS_AHEAD = 90;

    private static final int SLOT_STEP_MINUTES = ServiceDurationPolicy.DEFAULT_SLOT_STEP_MINUTES;

    private final FindPublicTenantUseCase tenantFinder;

    private final AuthorizePublicBookingAccessUseCase authorization;

    private final BookingRepositoryPort bookings;

    private final BookingPolicyRepositoryPort policies;

    private final BookingRescheduleHistoryRepositoryPort reschedules;

    private final FindAvailableSlotsUseCase findAvailableSlots;

    private final TenantTimezonePort timezonePort;

    private final PublicBookingAccessRateLimitService rateLimit;

    private final Clock clock;

    public FindPublicBookingRescheduleAvailabilityUseCase(
            FindPublicTenantUseCase tenantFinder,
            AuthorizePublicBookingAccessUseCase authorization,
            BookingRepositoryPort bookings,
            BookingPolicyRepositoryPort policies,
            BookingRescheduleHistoryRepositoryPort reschedules,
            FindAvailableSlotsUseCase findAvailableSlots,
            TenantTimezonePort timezonePort,
            PublicBookingAccessRateLimitService rateLimit,
            Clock clock
    ) {
        this.tenantFinder = tenantFinder;
        this.authorization = authorization;
        this.bookings = bookings;
        this.policies = policies;
        this.reschedules = reschedules;
        this.findAvailableSlots = findAvailableSlots;
        this.timezonePort = timezonePort;
        this.rateLimit = rateLimit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Result execute(
            String slug,
            UUID bookingId,
            String rawToken,
            LocalDate from,
            LocalDate to
    ) {

        // 1. Resolver o estabelecimento público.
        UUID tenantId = tenantFinder.execute(slug).id();

        // 2. Autorizar antes de acessar os dados da reserva.
        authorization.execute(
                tenantId,
                bookingId,
                rawToken
        );

        // 3. Consumir a cota de leitura autorizada.
        rateLimit.enforceRead(
                tenantId,
                bookingId
        );

        // 4. Recuperar o agendamento original.
        Booking booking = bookings.findById(
                tenantId,
                bookingId
        ).orElseThrow(
                BookingNotFoundException::new
        );

        // 5. Recuperar as políticas.
        BookingPolicy policy = policies
                .findByTenantId(tenantId)
                .orElseGet(BookingPolicy::defaults);

        // 6. Contabilizar reagendamentos anteriores.
        long rescheduleCount = reschedules.countByBookingId(
                tenantId,
                bookingId
        );

        Instant now = clock.instant();

        // 7. Validar a elegibilidade da reserva.
        BookingRescheduleValidator.validatePublicEligibility(
                booking,
                policy,
                now,
                rescheduleCount
        );

        // 7.1. Validar a elegibilidade operacional.
        if (!bookings.isOperationallyEligible(
                tenantId,
                booking.professionalId(),
                booking.serviceId()
        )) {

            throw new BookingConflictException(
                    "O serviço ou profissional não está "
                            + "disponível para reagendamento."
            );
        }

        // 8. Resolver o fuso utilizado pelo motor de agenda.
        ZoneId zone = timezonePort.timezone(tenantId);

        LocalDate today = now.atZone(zone).toLocalDate();

        // 9. Validar o período solicitado.
        validateRange(from, to, today);

        // 10. Calcular os limites da política vigente.
        Instant minimumStart = now.plus(
                policy.minimumBookingNoticeMinutes(),
                ChronoUnit.MINUTES
        );

        Instant maximumStart = now.plus(
                policy.maximumBookingAdvanceDays(),
                ChronoUnit.DAYS
        );

        LocalDate maximumDate = maximumStart
                .atZone(zone)
                .toLocalDate();

        List<Day> days = new ArrayList<>();

        // 11. Consultar os dias do período.
        for (
                LocalDate date = from;
                !date.isAfter(to);
                date = date.plusDays(1)
        ) {

            // Não consultar o banco para dias totalmente
            // fora da política de antecedência máxima.
            if (date.isAfter(maximumDate)) {

                days.add(new Day(date, List.of()));

                continue;
            }

            List<AvailableSlot> candidates =
                    findAvailableSlots.execute(
                            tenantId,
                            booking.professionalId(),
                            date,
                            booking.durationMinutesSnapshot(),
                            booking.bufferBeforeMinutesSnapshot(),
                            booking.bufferAfterMinutesSnapshot(),
                            SLOT_STEP_MINUTES,
                            booking.id()
                    );

            // 12. Aplicar as regras específicas do reagendamento.
            List<Slot> slots = candidates.stream()
                    .filter(slot -> {

                        Instant start = slot.start().toInstant();

                        return start.isAfter(now)
                                && !start.equals(booking.start())
                                && !start.isBefore(minimumStart)
                                && !start.isAfter(maximumStart);
                    })
                    .map(slot -> new Slot(
                            slot.start().toInstant(),
                            slot.end().toInstant()
                    ))
                    .toList();

            days.add(new Day(date, slots));
        }

        // 13. Revalidar a credencial antes de retornar.
        authorization.execute(
                tenantId,
                bookingId,
                rawToken
        );

        // 14. Retornar exclusivamente os dados necessários.
        return new Result(
                booking.id(),
                booking.scheduleRevision(),
                booking.start(),
                booking.end(),
                zone.getId(),
                booking.durationMinutesSnapshot(),
                from,
                to,
                List.copyOf(days)
        );
    }

    private void validateRange(
            LocalDate from,
            LocalDate to,
            LocalDate today
    ) {

        if (from == null || to == null) {

            throw new IllegalArgumentException(
                    "As datas inicial e final são obrigatórias."
            );
        }

        if (to.isBefore(from)) {

            throw new IllegalArgumentException(
                    "A data final não pode ser anterior à inicial."
            );
        }

        if (ChronoUnit.DAYS.between(from, to) >= MAX_QUERY_DAYS) {

            throw new IllegalArgumentException(
                    "O período máximo de consulta é de 7 dias."
            );
        }

        if (from.isBefore(today)) {

            throw new IllegalArgumentException(
                    "Não é permitido consultar datas passadas."
            );
        }

        if (to.isAfter(today.plusDays(MAX_DAYS_AHEAD))) {

            throw new IllegalArgumentException(
                    "Data fora do período permitido de consulta."
            );
        }
    }

    public record Result(
            UUID bookingId,
            long scheduleRevision,
            Instant currentStart,
            Instant currentEnd,
            String timezone,
            int durationMinutes,
            LocalDate from,
            LocalDate to,
            List<Day> days
    ) {
    }

    public record Day(
            LocalDate date,
            List<Slot> slots
    ) {
    }

    public record Slot(
            Instant start,
            Instant end
    ) {
    }
}
