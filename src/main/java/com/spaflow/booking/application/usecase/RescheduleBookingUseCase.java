package com.spaflow.booking.application.usecase;

import com.spaflow.availability.application.port.out.TenantTimezonePort;
import com.spaflow.availability.application.usecase.FindAvailableSlotsUseCase;
import com.spaflow.availability.domain.model.AvailableSlot;
import com.spaflow.booking.application.model.BookingPolicyOverride;
import com.spaflow.booking.application.port.out.BookingPolicyRepositoryPort;
import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.domain.exception.BookingConflictException;
import com.spaflow.booking.domain.exception.BookingNotFoundException;
import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.domain.model.BookingPolicy;
import com.spaflow.booking.domain.service.BookingPolicyValidator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
public class RescheduleBookingUseCase {

    private static final Logger log =
            LoggerFactory.getLogger(RescheduleBookingUseCase.class);

    private static final int SLOT_STEP_MINUTES = 15;

    private final BookingRepositoryPort repository;
    private final FindAvailableSlotsUseCase findAvailableSlots;
    private final TenantTimezonePort timezonePort;
    private final RecordBookingRescheduleHistoryUseCase historyUseCase;
    private final Clock clock;
    private final ExpireProfessionalPendingBookingsUseCase expireProfessionalPendingBookings;
    private final BookingPolicyRepositoryPort bookingPolicyRepository;
    private final RecordBookingPolicyOverrideAuditUseCase overrideAuditUseCase;

    public RescheduleBookingUseCase(
            BookingRepositoryPort repository,
            FindAvailableSlotsUseCase findAvailableSlots,
            TenantTimezonePort timezonePort,
            RecordBookingRescheduleHistoryUseCase historyUseCase,
            Clock clock, ExpireProfessionalPendingBookingsUseCase expireProfessionalPendingBookings, BookingPolicyRepositoryPort bookingPolicyRepository, RecordBookingPolicyOverrideAuditUseCase overrideAuditUseCase
    ) {
        this.repository = repository;
        this.findAvailableSlots = findAvailableSlots;
        this.timezonePort = timezonePort;
        this.historyUseCase = historyUseCase;
        this.clock = clock;
        this.expireProfessionalPendingBookings = expireProfessionalPendingBookings;
        this.bookingPolicyRepository = bookingPolicyRepository;
        this.overrideAuditUseCase = overrideAuditUseCase;
    }

    @Transactional
    public Booking execute(
            UUID tenantId,
            UUID bookingId,
            Instant requestedStart,
            UUID changedBy,
            String reason
    ) {
        return execute(
                tenantId,
                bookingId,
                requestedStart,
                changedBy,
                reason,
                BookingPolicyOverride.none()
        );
    }

    @Transactional
    public Booking execute(
            UUID tenantId,
            UUID bookingId,
            Instant requestedStart,
            UUID changedBy,
            String reason,
            BookingPolicyOverride override
    ) {

        // 1. Validar os parâmetros recebidos.
        Objects.requireNonNull(tenantId, "Tenant obrigatório.");
        Objects.requireNonNull(bookingId, "Agendamento obrigatório.");
        Objects.requireNonNull(requestedStart, "Novo horário obrigatório.");
        Objects.requireNonNull(changedBy, "Usuário obrigatório.");

        if (reason != null && reason.length() > 500) {
            throw new IllegalArgumentException(
                    "O motivo deve possuir até 500 caracteres."
            );
        }

        // 2. Buscar o agendamento atual.
        Booking current = repository.findById(
                tenantId,
                bookingId
        ).orElseThrow(BookingNotFoundException::new);

        // 3. Aplicar as regras de negócio do domínio.
        Instant now = clock.instant();

        BookingPolicy policy = bookingPolicyRepository
                .findByTenantId(tenantId)
                .orElseGet(BookingPolicy::defaults);

        BookingPolicyValidator.validateReschedule(
                policy,
                current.start(),
                requestedStart,
                now,
                override.shouldBypassAdvanceRules()
        );

        Booking updated = current.reschedule(
                requestedStart,
                now
        );

        expireProfessionalPendingBookings.execute(
                tenantId,
                current.professionalId(),
                updated.occupiedStart(),
                updated.occupiedEnd()
        );

        // 4. Identificar a data no fuso horário do estabelecimento.
        ZoneId zone = timezonePort.timezone(tenantId);

        LocalDate localDate = requestedStart
                .atZone(zone)
                .toLocalDate();

        // 5. Buscar horários disponíveis,
        // ignorando apenas o próprio agendamento.
        List<AvailableSlot> slots = findAvailableSlots.execute(
                tenantId,
                current.professionalId(),
                localDate,
                current.durationMinutesSnapshot(),
                current.bufferBeforeMinutesSnapshot(),
                current.bufferAfterMinutesSnapshot(),
                SLOT_STEP_MINUTES,
                bookingId
        );

        // 6. Verificar se o horário solicitado está disponível.
        boolean available = slots.stream().anyMatch(
                slot -> slot.start()
                        .toInstant()
                        .equals(requestedStart)
        );

        log.info(
                "Reagendamento: bookingId={}, requestedStart={}, " +
                        "localDate={}, timezone={}, slotsEncontrados={}",
                bookingId,
                requestedStart,
                localDate,
                zone,
                slots.size()
        );

        slots.forEach(slot ->
                log.info(
                        "Slot disponível: {}",
                        slot.start().toInstant()
                )
        );

        log.debug(
                "Reagendamento: bookingId={}, slotsEncontrados={}",
                bookingId,
                slots.size()
        );

        if (!available) {
            throw new BookingConflictException(
                    "O novo horário não está disponível."
            );
        }

        // 7. Atualizar os horários com controle de concorrência.
        boolean changed = repository.updateScheduleIfCurrent(
                tenantId,
                bookingId,
                current.status(),
                current.start(),
                current.updatedAt(),
                updated.start(),
                updated.end(),
                updated.occupiedStart(),
                updated.occupiedEnd(),
                now
        );

        if (!changed) {
            throw new BookingConflictException(
                    "O agendamento foi alterado por outra operação. "
                            + "Consulte os dados atualizados e tente novamente."
            );
        }

        // 8. Registrar o histórico na mesma transação.
        historyUseCase.execute(
                tenantId,
                bookingId,
                current.start(),
                current.end(),
                updated.start(),
                updated.end(),
                changedBy,
                reason
        );

        overrideAuditUseCase.execute(
                tenantId,
                bookingId,
                changedBy,
                "RESCHEDULE",
                override
        );

        // 9. Retornar o agendamento atualizado.
        return updated;
    }
}
