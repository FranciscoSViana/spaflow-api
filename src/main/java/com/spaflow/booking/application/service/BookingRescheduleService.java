package com.spaflow.booking.application.service;

import com.spaflow.availability.application.port.out.TenantTimezonePort;
import com.spaflow.availability.application.usecase.FindAvailableSlotsUseCase;
import com.spaflow.availability.domain.model.AvailableSlot;
import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.application.usecase.ExpireProfessionalPendingBookingsUseCase;
import com.spaflow.booking.application.usecase.RecordBookingRescheduleHistoryUseCase;
import com.spaflow.booking.domain.exception.BookingConflictException;
import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.domain.model.BookingActor;
import com.spaflow.booking.domain.model.BookingActorType;
import com.spaflow.shared.domain.policy.ServiceDurationPolicy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
public class BookingRescheduleService {

    private static final int SLOT_STEP_MINUTES = ServiceDurationPolicy.DEFAULT_SLOT_STEP_MINUTES;

    private final BookingRepositoryPort repository;

    private final FindAvailableSlotsUseCase findAvailableSlots;

    private final TenantTimezonePort timezonePort;

    private final RecordBookingRescheduleHistoryUseCase historyUseCase;

    private final ExpireProfessionalPendingBookingsUseCase expirationUseCase;

    public BookingRescheduleService(
            BookingRepositoryPort repository,
            FindAvailableSlotsUseCase findAvailableSlots,
            TenantTimezonePort timezonePort,
            RecordBookingRescheduleHistoryUseCase historyUseCase,
            ExpireProfessionalPendingBookingsUseCase expirationUseCase
    ) {

        this.repository = repository;
        this.findAvailableSlots = findAvailableSlots;
        this.timezonePort = timezonePort;
        this.historyUseCase = historyUseCase;
        this.expirationUseCase = expirationUseCase;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Booking execute(
            UUID tenantId,
            UUID bookingId,
            Booking current,
            Instant requestedStart,
            Instant now,
            BookingActor actor,
            String reason
    ) {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(bookingId);
        Objects.requireNonNull(current);
        Objects.requireNonNull(requestedStart);
        Objects.requireNonNull(now);
        Objects.requireNonNull(actor);

        if (reason != null && reason.length() > 500) {

            throw new IllegalArgumentException(
                    "O motivo deve possuir até 500 caracteres."
            );
        }

        // 1. Construir o novo estado do agendamento.
        Booking updated = current.reschedule(
                requestedStart,
                now
        );

        // Validar a elegibilidade operacional antes
        // de qualquer alteração persistente.
        if (!repository.isOperationallyEligible(
                tenantId,
                current.professionalId(),
                current.serviceId()
        )) {

            throw new BookingConflictException(
                    "O serviço ou profissional não está "
                            + "disponível para reagendamento."
            );
        }

        // 2. Liberar reservas expiradas que possam
        // ocupar o novo intervalo solicitado.
        expirationUseCase.execute(
                tenantId,
                current.professionalId(),
                updated.occupiedStart(),
                updated.occupiedEnd()
        );

        // 3. Identificar a data no fuso do estabelecimento.
        ZoneId zone = timezonePort.timezone(tenantId);

        LocalDate localDate = requestedStart
                .atZone(zone)
                .toLocalDate();

        // 4. Consultar disponibilidade física utilizando
        // as condições originalmente contratadas.
        List<AvailableSlot> slots =
                findAvailableSlots.executeForWrite(
                        tenantId,
                        current.professionalId(),
                        localDate,
                        current.durationMinutesSnapshot(),
                        current.bufferBeforeMinutesSnapshot(),
                        current.bufferAfterMinutesSnapshot(),
                        SLOT_STEP_MINUTES,
                        bookingId
                );

        boolean available = slots.stream().anyMatch(
                slot -> slot.start()
                        .toInstant()
                        .equals(requestedStart)
        );

        /*
         * Recuperação controlada da janela residual de expiração.
         *
         * Uma reserva pendente pode vencer após a primeira
         * expiração direcionada.
         *
         * Quando o horário estiver fisicamente indisponível,
         * executar uma segunda expiração direcionada.
         *
         * Reconsultar a disponibilidade independentemente
         * da quantidade de reservas expiradas, pois outra
         * transação pode ter liberado o intervalo.
         *
         * O próprio agendamento continua excluído
         * da consulta de ocupação física.
         *
         * Preservar a transação existente e não executar
         * retry da atualização do agendamento.
         */
        if (!available) {

            expirationUseCase.execute(
                    tenantId,
                    current.professionalId(),
                    updated.occupiedStart(),
                    updated.occupiedEnd()
            );

            available = findAvailableSlots.executeForWrite(
                    tenantId,
                    current.professionalId(),
                    localDate,
                    current.durationMinutesSnapshot(),
                    current.bufferBeforeMinutesSnapshot(),
                    current.bufferAfterMinutesSnapshot(),
                    SLOT_STEP_MINUTES,
                    bookingId
            ).stream().anyMatch(
                    slot -> slot.start()
                            .toInstant()
                            .equals(requestedStart)
            );
        }

        if (!available) {

            throw new BookingConflictException(
                    "O novo horário não está disponível."
            );
        }

        // 5. Atualização condicional com controle de concorrência.
        boolean changed = repository.updateScheduleIfCurrent(
                tenantId,
                bookingId,
                current.status(),
                current.start(),
                current.updatedAt(),
                current.scheduleRevision(),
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

        // 6. Registrar o histórico na mesma transação.
        if (actor.type() == BookingActorType.ADMIN_USER) {

            historyUseCase.execute(
                    tenantId,
                    bookingId,
                    current.start(),
                    current.end(),
                    updated.start(),
                    updated.end(),
                    actor.userId(),
                    reason
            );

        } else {

            historyUseCase.executeWithActor(
                    tenantId,
                    bookingId,
                    current.start(),
                    current.end(),
                    updated.start(),
                    updated.end(),
                    actor,
                    reason
            );
        }

        return updated;
    }
}
