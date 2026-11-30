package com.spaflow.booking.application.usecase;

import com.spaflow.availability.application.port.out.TenantTimezonePort;
import com.spaflow.availability.application.usecase.FindAvailableSlotsUseCase;
import com.spaflow.availability.domain.model.AvailableSlot;
import com.spaflow.booking.application.model.BookingPolicyOverride;
import com.spaflow.booking.application.port.out.BookingPolicyRepositoryPort;
import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.application.port.out.ServiceSnapshot;
import com.spaflow.booking.domain.exception.BookingConflictException;
import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.domain.model.BookingPolicy;
import com.spaflow.booking.domain.model.BookingStatus;
import com.spaflow.booking.domain.service.BookingPolicyValidator;
import com.spaflow.shared.application.port.out.ScheduleLockPort;
import com.spaflow.shared.domain.policy.ServiceDurationPolicy;
import com.spaflow.tenant.application.port.out.TenantSettingsRepositoryPort;
import com.spaflow.tenant.domain.model.TenantSettings;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
public class CreateBookingUseCase {

    private static final int SLOT_STEP_MINUTES = ServiceDurationPolicy.DEFAULT_SLOT_STEP_MINUTES;

    private static final int DEFAULT_PENDING_TTL_MINUTES = 30;

    private final TenantSettingsRepositoryPort tenantSettingsRepository;
    private final BookingRepositoryPort repository;
    private final FindAvailableSlotsUseCase findAvailableSlots;
    private final TenantTimezonePort timezonePort;
    private final Clock clock;
    private final RecordBookingStatusHistoryUseCase historyUseCase;

    private final ExpireProfessionalPendingBookingsUseCase expireProfessionalPendingBookings;

    private final BookingPolicyRepositoryPort bookingPolicyRepository;

    private final RecordBookingPolicyOverrideAuditUseCase overrideAuditUseCase;

    private final ScheduleLockPort scheduleLock;

    public CreateBookingUseCase(
            TenantSettingsRepositoryPort tenantSettingsRepository,
            BookingRepositoryPort repository,
            FindAvailableSlotsUseCase findAvailableSlots,
            TenantTimezonePort timezonePort,
            Clock clock,
            RecordBookingStatusHistoryUseCase historyUseCase,
            ExpireProfessionalPendingBookingsUseCase
                    expireProfessionalPendingBookings,
            BookingPolicyRepositoryPort bookingPolicyRepository,
            RecordBookingPolicyOverrideAuditUseCase overrideAuditUseCase,
            ScheduleLockPort scheduleLock
    ) {

        this.tenantSettingsRepository = tenantSettingsRepository;
        this.repository = repository;
        this.findAvailableSlots = findAvailableSlots;
        this.timezonePort = timezonePort;
        this.clock = clock;
        this.historyUseCase = historyUseCase;

        this.expireProfessionalPendingBookings =
                expireProfessionalPendingBookings;

        this.bookingPolicyRepository = bookingPolicyRepository;
        this.overrideAuditUseCase = overrideAuditUseCase;
        this.scheduleLock = scheduleLock;
    }

    @Transactional
    public Booking execute(
            UUID tenantId,
            UUID customerId,
            UUID professionalId,
            UUID serviceId,
            Instant requestedStart,
            String customerMessage,
            UUID changedBy
    ) {

        return execute(
                tenantId,
                customerId,
                professionalId,
                serviceId,
                requestedStart,
                customerMessage,
                changedBy,
                BookingPolicyOverride.none()
        );
    }

    @Transactional
    public Booking execute(
            UUID tenantId,
            UUID customerId,
            UUID professionalId,
            UUID serviceId,
            Instant requestedStart,
            String customerMessage,
            UUID changedBy,
            BookingPolicyOverride override
    ) {

        Objects.requireNonNull(
                tenantId,
                "Tenant obrigatório."
        );

        Objects.requireNonNull(
                customerId,
                "Cliente obrigatório."
        );

        Objects.requireNonNull(
                professionalId,
                "Profissional obrigatório."
        );

        Objects.requireNonNull(
                serviceId,
                "Serviço obrigatório."
        );

        Objects.requireNonNull(
                requestedStart,
                "Data de início obrigatória."
        );

        Objects.requireNonNull(
                override,
                "Exceção administrativa obrigatória."
        );

        // Serializar operações que modificam a agenda.
        scheduleLock.acquire(tenantId);

        // 1. Validar horário solicitado.
        Instant now = clock.instant();

        if (!requestedStart.isAfter(now)) {

            throw new IllegalArgumentException(
                    "Não é permitido agendar horários passados."
            );
        }

        BookingPolicy policy = bookingPolicyRepository
                .findByTenantId(tenantId)
                .orElseGet(BookingPolicy::defaults);

        BookingPolicyValidator.validateBookingAdvance(
                policy,
                requestedStart,
                now,
                override.shouldBypassAdvanceRules()
        );

        // 2. Validar cliente no tenant.
        if (!repository.customerExists(
                tenantId,
                customerId
        )) {

            throw new IllegalArgumentException(
                    "Cliente não encontrado neste estabelecimento."
            );
        }

        // 3. Buscar serviço e validar profissional.
        ServiceSnapshot service = repository.findServiceSnapshot(
                tenantId,
                professionalId,
                serviceId
        ).orElseThrow(() -> new IllegalArgumentException(
                "Serviço indisponível para o profissional informado."
        ));

        validateServiceDuration(service);

        // 4. Calcular os intervalos antes de consultar disponibilidade.
        Instant serviceEnd = requestedStart.plusSeconds(
                Math.multiplyExact(
                        service.durationMinutes(),
                        60L
                )
        );

        Instant occupiedStart = requestedStart.minusSeconds(
                Math.multiplyExact(
                        service.bufferBeforeMinutes(),
                        60L
                )
        );

        Instant occupiedEnd = serviceEnd.plusSeconds(
                Math.multiplyExact(
                        service.bufferAfterMinutes(),
                        60L
                )
        );

        // 5. Resolver timezone e data local do tenant.
        ZoneId zone = timezonePort.timezone(tenantId);

        LocalDate localDate = requestedStart
                .atZone(zone)
                .toLocalDate();

        // 6. Expirar reservas vencidas que ocupam o intervalo.
        // Executado na mesma transação da criação.
        expireProfessionalPendingBookings.execute(
                tenantId,
                professionalId,
                occupiedStart,
                occupiedEnd
        );

        // 7. Consultar disponibilidade física.
        List<AvailableSlot> slots =
                findAvailableSlots.executeForWrite(
                        tenantId,
                        professionalId,
                        localDate,
                        service.durationMinutes(),
                        service.bufferBeforeMinutes(),
                        service.bufferAfterMinutes(),
                        SLOT_STEP_MINUTES,
                        null
                );

        boolean available = slots.stream().anyMatch(
                slot -> slot.start()
                        .toInstant()
                        .equals(requestedStart)
        );

        /*
         * Recuperação controlada da janela residual de expiração.
         *
         * Uma reserva pode vencer após a primeira expiração
         * direcionada e permanecer fisicamente ocupada.
         *
         * Quando o horário estiver indisponível, executar uma
         * segunda expiração direcionada e consultar novamente
         * a disponibilidade física.
         *
         * A segunda consulta é obrigatória independentemente
         * da quantidade de reservas expiradas nesta transação,
         * pois o scheduler pode ter liberado o intervalo
         * numa transação concorrente.
         *
         * Não executar retry de persistência nem abrir
         * uma nova transação.
         */
        if (!available) {

            expireProfessionalPendingBookings.execute(
                    tenantId,
                    professionalId,
                    occupiedStart,
                    occupiedEnd
            );

            available = findAvailableSlots.executeForWrite(
                    tenantId,
                    professionalId,
                    localDate,
                    service.durationMinutes(),
                    service.bufferBeforeMinutes(),
                    service.bufferAfterMinutes(),
                    SLOT_STEP_MINUTES,
                    null
            ).stream().anyMatch(
                    slot -> slot.start()
                            .toInstant()
                            .equals(requestedStart)
            );
        }

        if (!available) {

            throw new BookingConflictException(
                    "O horário solicitado não está disponível."
            );
        }

        // 8. Consultar TTL de confirmação configurado.
        int pendingTtlMinutes = tenantSettingsRepository
                .findByTenantId(tenantId)
                .map(TenantSettings::pendingTtlMinutes)
                .orElse(DEFAULT_PENDING_TTL_MINUTES);

        if (pendingTtlMinutes < 5
                || pendingTtlMinutes > 1440) {

            throw new IllegalStateException(
                    "TTL de confirmação inválido para o estabelecimento."
            );
        }

        // 9. Calcular vencimento da confirmação.
        Instant createdAt = clock.instant();

        Instant expiresAt = createdAt.plus(
                pendingTtlMinutes,
                ChronoUnit.MINUTES
        );

        // 10. Construir agendamento.
        Booking booking = new Booking(
                UUID.randomUUID(),
                tenantId,
                customerId,
                professionalId,
                serviceId,
                requestedStart,
                serviceEnd,
                occupiedStart,
                occupiedEnd,
                BookingStatus.PENDING_CONFIRMATION,
                service.name(),
                service.durationMinutes(),
                service.bufferBeforeMinutes(),
                service.bufferAfterMinutes(),
                service.price(),
                customerMessage,
                expiresAt,
                createdAt,
                createdAt
        );

        // 11. Persistir agendamento.
        Booking saved = repository.save(booking);

        // 12. Registrar histórico de criação.
        historyUseCase.execute(
                tenantId,
                booking.id(),
                null,
                BookingStatus.PENDING_CONFIRMATION,
                changedBy,
                null
        );

        // 13. Registrar eventual exceção administrativa.
        overrideAuditUseCase.execute(
                tenantId,
                saved.id(),
                changedBy,
                "CREATE",
                override
        );

        return saved;
    }

    private void validateServiceDuration(
            ServiceSnapshot service
    ) {

        Objects.requireNonNull(
                service,
                "Snapshot do serviço obrigatório."
        );

        if (!ServiceDurationPolicy.isValidDuration(
                service.durationMinutes()
        )) {

            throw new IllegalArgumentException(
                    ServiceDurationPolicy.durationValidationMessage()
            );
        }

        if (!ServiceDurationPolicy.isValidBuffer(
                service.bufferBeforeMinutes()
        )) {

            throw new IllegalArgumentException(
                    ServiceDurationPolicy.bufferValidationMessage(
                            "Buffer anterior"
                    )
            );
        }

        if (!ServiceDurationPolicy.isValidBuffer(
                service.bufferAfterMinutes()
        )) {

            throw new IllegalArgumentException(
                    ServiceDurationPolicy.bufferValidationMessage(
                            "Buffer posterior"
                    )
            );
        }
    }
}
