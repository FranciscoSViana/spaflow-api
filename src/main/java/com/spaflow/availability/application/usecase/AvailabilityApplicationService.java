package com.spaflow.availability.application.usecase;

import com.spaflow.availability.application.port.out.AvailabilityRepositoryPort;
import com.spaflow.availability.domain.exception.WeeklyHoursConflictException;
import com.spaflow.availability.domain.exception.WeeklyHoursNotFoundException;
import com.spaflow.availability.domain.exception.WeeklyHoursOverlapException;
import com.spaflow.availability.domain.model.TimeBlock;
import com.spaflow.availability.domain.model.WeeklyHours;
import com.spaflow.shared.application.port.out.ScheduleLockPort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalTime;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
public class AvailabilityApplicationService {

    private final AvailabilityRepositoryPort repository;

    private final ScheduleLockPort scheduleLock;

    private final WeeklyHoursBookingProtectionService bookingProtection;

    private final TimeBlockBookingProtectionService timeBlockBookingProtection;

    public AvailabilityApplicationService(
            AvailabilityRepositoryPort repository,
            ScheduleLockPort scheduleLock,
            WeeklyHoursBookingProtectionService bookingProtection, TimeBlockBookingProtectionService timeBlockBookingProtection
    ) {
        this.repository = repository;
        this.scheduleLock = scheduleLock;
        this.bookingProtection = bookingProtection;
        this.timeBlockBookingProtection = timeBlockBookingProtection;
    }

    @Transactional
    public WeeklyHours addHours(
            UUID tenantId,
            UUID professionalId,
            DayOfWeek dayOfWeek,
            LocalTime start,
            LocalTime end
    ) {

        Objects.requireNonNull(
                tenantId,
                "Tenant obrigatório."
        );

        WeeklyHours candidate = new WeeklyHours(
                UUID.randomUUID(),
                tenantId,
                professionalId,
                dayOfWeek,
                start,
                end
        );

        // Adquirir o lock antes das consultas de disponibilidade.
        scheduleLock.acquire(tenantId);

        checkProfessional(
                tenantId,
                professionalId
        );

        boolean overlaps = repository.hours(
                tenantId,
                professionalId,
                dayOfWeek
        ).stream().anyMatch(existing ->
                start.isBefore(existing.end())
                        && existing.start().isBefore(end)
        );

        if (overlaps) {
            throw new IllegalArgumentException(
                    "Já existe expediente sobreposto."
            );
        }

        repository.saveHours(candidate);

        return candidate;
    }

    @Transactional(readOnly = true)
    public List<WeeklyHours> hours(
            UUID tenantId,
            UUID professionalId
    ) {

        Objects.requireNonNull(
                tenantId,
                "Tenant obrigatório."
        );

        checkProfessional(
                tenantId,
                professionalId
        );

        return repository.hours(
                tenantId,
                professionalId
        );
    }

    @Transactional(readOnly = true)
    public WeeklyHours findHours(
            UUID tenantId,
            UUID hoursId
    ) {

        Objects.requireNonNull(
                tenantId,
                "Tenant obrigatório."
        );

        Objects.requireNonNull(
                hoursId,
                "Expediente obrigatório."
        );

        return repository.findHoursById(
                tenantId,
                hoursId
        ).orElseThrow(
                WeeklyHoursNotFoundException::new
        );
    }

    @Transactional
    public WeeklyHours updateHours(
            UUID tenantId,
            UUID hoursId,
            DayOfWeek dayOfWeek,
            LocalTime start,
            LocalTime end
    ) {

        Objects.requireNonNull(
                tenantId,
                "Tenant obrigatório."
        );

        Objects.requireNonNull(
                hoursId,
                "Expediente obrigatório."
        );

        // 1. Serializar alterações de agenda do tenant.
        scheduleLock.acquire(tenantId);

        // 2. Consultar e bloquear o expediente atual.
        WeeklyHours current = repository.findHoursByIdForUpdate(
                tenantId,
                hoursId
        ).orElseThrow(
                WeeklyHoursNotFoundException::new
        );

        // 3. Construir o estado proposto.
        WeeklyHours candidate = new WeeklyHours(
                current.id(),
                current.tenantId(),
                current.professionalId(),
                dayOfWeek,
                start,
                end
        );

        // 4. Evitar atualizações desnecessárias.
        if (current.equals(candidate)) {
            return current;
        }

        // 5. Verificar sobreposição com outros expedientes.
        boolean overlaps = repository.existsOverlappingHours(
                tenantId,
                current.professionalId(),
                candidate.dayOfWeek(),
                candidate.start(),
                candidate.end(),
                current.id()
        );

        if (overlaps) {
            throw new WeeklyHoursOverlapException();
        }

        // 6. Proteger os agendamentos existentes.
        bookingProtection.validateUpdate(
                current,
                candidate
        );

        // 7. Persistir somente após todas as validações.
        boolean updated = repository.updateHours(candidate);

        if (!updated) {
            throw new WeeklyHoursConflictException();
        }

        return candidate;
    }

    @Transactional
    public void deleteHours(
            UUID tenantId,
            UUID hoursId
    ) {

        Objects.requireNonNull(
                tenantId,
                "Tenant obrigatório."
        );

        Objects.requireNonNull(
                hoursId,
                "Expediente obrigatório."
        );

        // 1. Adquirir o lock da agenda.
        scheduleLock.acquire(tenantId);

        // 2. Consultar e bloquear o expediente.
        WeeklyHours current = repository.findHoursByIdForUpdate(
                tenantId,
                hoursId
        ).orElseThrow(
                WeeklyHoursNotFoundException::new
        );

        // 3. Verificar se a exclusão afeta agendamentos.
        bookingProtection.validateDeletion(current);

        // 4. Excluir somente se a operação for segura.
        boolean deleted = repository.deleteHours(
                current.tenantId(),
                current.id()
        );

        if (!deleted) {
            throw new WeeklyHoursConflictException();
        }
    }

    @Transactional
    public TimeBlock addBlock(
            UUID tenantId,
            UUID professionalId,
            Instant start,
            Instant end,
            String reason
    ) {

        Objects.requireNonNull(
                tenantId,
                "Tenant obrigatório."
        );

        // 1. Construir e validar o bloqueio.
        TimeBlock block = new TimeBlock(
                UUID.randomUUID(),
                tenantId,
                professionalId,
                start,
                end,
                reason
        );

        // 2. Serializar operações que modificam a agenda.
        scheduleLock.acquire(tenantId);

        // 3. Validar o profissional dentro do tenant.
        checkProfessional(
                tenantId,
                professionalId
        );

        // 4. Proteger os agendamentos existentes.
        timeBlockBookingProtection.validateCreation(
                block
        );

        // 5. Persistir somente se não houver conflitos.
        repository.saveBlock(block);

        return block;
    }

    @Transactional(readOnly = true)
    public List<WeeklyHours> hours(
            UUID tenantId,
            UUID professionalId,
            DayOfWeek dayOfWeek
    ) {

        Objects.requireNonNull(tenantId, "Tenant obrigatório.");
        Objects.requireNonNull(dayOfWeek, "Dia obrigatório.");

        checkProfessional(tenantId, professionalId);

        return repository.hours(
                tenantId,
                professionalId,
                dayOfWeek
        );
    }

    @Transactional(readOnly = true)
    public List<TimeBlock> blocks(
            UUID tenantId,
            UUID professionalId,
            Instant from,
            Instant to
    ) {

        Objects.requireNonNull(tenantId, "Tenant obrigatório.");

        checkProfessional(tenantId, professionalId);

        if (from == null || to == null || !from.isBefore(to)) {
            throw new IllegalArgumentException(
                    "Intervalo de consulta inválido."
            );
        }

        return repository.blocks(
                tenantId,
                professionalId,
                from,
                to
        );
    }

    private void checkProfessional(
            UUID tenantId,
            UUID professionalId
    ) {

        if (professionalId != null
                && !repository.professionalBelongsToTenant(
                tenantId,
                professionalId
        )) {

            throw new IllegalArgumentException(
                    "Profissional não pertence ao tenant."
            );
        }
    }
}
