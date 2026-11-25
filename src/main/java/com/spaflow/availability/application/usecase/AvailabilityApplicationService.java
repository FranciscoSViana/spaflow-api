package com.spaflow.availability.application.usecase;

import com.spaflow.availability.application.port.out.AvailabilityRepositoryPort;
import com.spaflow.availability.domain.model.TimeBlock;
import com.spaflow.availability.domain.model.WeeklyHours;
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

    public AvailabilityApplicationService(
            AvailabilityRepositoryPort repository
    ) {
        this.repository = repository;
    }

    @Transactional
    public WeeklyHours addHours(
            UUID tenantId,
            UUID professionalId,
            DayOfWeek dayOfWeek,
            LocalTime start,
            LocalTime end
    ) {

        Objects.requireNonNull(tenantId, "Tenant obrigatório.");

        checkProfessional(tenantId, professionalId);

        WeeklyHours candidate = new WeeklyHours(
                UUID.randomUUID(),
                tenantId,
                professionalId,
                dayOfWeek,
                start,
                end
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

    @Transactional
    public TimeBlock addBlock(
            UUID tenantId,
            UUID professionalId,
            Instant start,
            Instant end,
            String reason
    ) {

        Objects.requireNonNull(tenantId, "Tenant obrigatório.");

        checkProfessional(tenantId, professionalId);

        TimeBlock block = new TimeBlock(
                UUID.randomUUID(),
                tenantId,
                professionalId,
                start,
                end,
                reason
        );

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
