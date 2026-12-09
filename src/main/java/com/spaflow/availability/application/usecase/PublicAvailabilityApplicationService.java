package com.spaflow.availability.application.usecase;

import com.spaflow.shared.domain.exception.PublicCatalogUnavailableException;

import com.spaflow.availability.domain.model.AvailableSlot;
import com.spaflow.booking.application.port.out.BookingPolicyRepositoryPort;
import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.application.port.out.ServiceSnapshot;
import com.spaflow.booking.domain.model.BookingPolicy;
import com.spaflow.booking.domain.service.BookingPolicyValidator;
import com.spaflow.service.application.port.out.PublicCatalogQueryPort;
import com.spaflow.shared.domain.policy.ServiceDurationPolicy;
import com.spaflow.tenant.application.usecase.FindPublicTenantUseCase;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@Service
public class PublicAvailabilityApplicationService {

    private static final int SLOT_STEP_MINUTES = ServiceDurationPolicy.DEFAULT_SLOT_STEP_MINUTES;

    private final FindPublicTenantUseCase tenantUseCase;
    private final PublicCatalogQueryPort publicCatalog;
    private final BookingRepositoryPort bookingRepository;
    private final BookingPolicyRepositoryPort policyRepository;
    private final FindAvailableSlotsUseCase findAvailableSlots;
    private final Clock clock;

    public PublicAvailabilityApplicationService(
            FindPublicTenantUseCase tenantUseCase,
            PublicCatalogQueryPort publicCatalog,
            BookingRepositoryPort bookingRepository,
            BookingPolicyRepositoryPort policyRepository,
            FindAvailableSlotsUseCase findAvailableSlots,
            Clock clock
    ) {
        this.tenantUseCase = tenantUseCase;
        this.publicCatalog = publicCatalog;
        this.bookingRepository = bookingRepository;
        this.policyRepository = policyRepository;
        this.findAvailableSlots = findAvailableSlots;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<AvailableSlot> execute(
            String slug,
            UUID serviceId,
            UUID professionalId,
            LocalDate date
    ) {
        if (serviceId == null
                || professionalId == null
                || date == null) {
            throw new IllegalArgumentException(
                    "Serviço, profissional e data são obrigatórios."
            );
        }

        // Resolve e valida o estabelecimento público.
        UUID tenantId = tenantUseCase.execute(slug).id();

        // Garante que o profissional está publicado
        // e vinculado ao serviço público solicitado.
        boolean published = publicCatalog
                .findProfessionals(tenantId, serviceId)
                .stream()
                .anyMatch(professional ->
                        professional.id().equals(professionalId)
                );

        if (!published) {
            throw new PublicCatalogUnavailableException(
                    PublicCatalogUnavailableException.Reason.SERVICE_OR_PROFESSIONAL_UNAVAILABLE
            );
        }

        // Reutiliza os mesmos dados usados na criação
        // de agendamentos.
        ServiceSnapshot service = bookingRepository
                .findServiceSnapshot(
                        tenantId,
                        professionalId,
                        serviceId
                )
                .orElseThrow(() ->
                        new PublicCatalogUnavailableException(
                    PublicCatalogUnavailableException.Reason.SERVICE_UNAVAILABLE
            )
                );

        BookingPolicy policy = policyRepository
                .findByTenantId(tenantId)
                .orElseGet(BookingPolicy::defaults);

        List<AvailableSlot> slots = findAvailableSlots.execute(
                tenantId,
                professionalId,
                date,
                service.durationMinutes(),
                service.bufferBeforeMinutes(),
                service.bufferAfterMinutes(),
                SLOT_STEP_MINUTES
        );

        Instant now = clock.instant();

        // Não permite exceções administrativas na consulta pública.
        return slots.stream()
                .filter(slot -> respectsPolicy(
                        policy,
                        slot.start().toInstant(),
                        now
                ))
                .toList();
    }

    private boolean respectsPolicy(
            BookingPolicy policy,
            Instant start,
            Instant now
    ) {
        try {
            BookingPolicyValidator.validateBookingAdvance(
                    policy,
                    start,
                    now
            );
            return true;
        } catch (com.spaflow.booking.domain.exception
                         .BookingConflictException exception) {
            return false;
        }
    }
}
