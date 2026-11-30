package com.spaflow.professional.domain.model;

import com.spaflow.professional.domain.exception.ProfessionalDomainException;
import com.spaflow.shared.domain.policy.ServiceDurationPolicy;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record ProfessionalService(
        UUID tenantId,
        UUID professionalId,
        UUID serviceId,
        BigDecimal customPrice,
        Integer customDurationMinutes,
        Instant createdAt
) {

    public ProfessionalService {

        if (tenantId == null || professionalId == null
                || serviceId == null || createdAt == null) {

            throw new ProfessionalDomainException(
                    "Identificação da especialidade inválida."
            );
        }

        if (customPrice != null
                && (customPrice.signum() < 0
                || customPrice.scale() > 2
                || customPrice.compareTo(
                new BigDecimal("9999999999.99")
        ) > 0)) {

            throw new ProfessionalDomainException(
                    "Preço personalizado inválido."
            );
        }

        if (!ServiceDurationPolicy.isValidCustomDuration(
                customDurationMinutes
        )) {

            throw new ProfessionalDomainException(
                    "Duração personalizada inválida."
            );
        }
    }

    public static ProfessionalService create(
            UUID tenantId,
            UUID professionalId,
            UUID serviceId,
            BigDecimal customPrice,
            Integer customDurationMinutes
    ) {
        return new ProfessionalService(
                tenantId,
                professionalId,
                serviceId,
                customPrice,
                customDurationMinutes,
                Instant.now()
        );
    }

    public BigDecimal effectivePrice(BigDecimal defaultPrice) {

        return customPrice != null
                ? customPrice
                : defaultPrice;
    }

    public int effectiveDuration(int defaultDuration) {

        return customDurationMinutes != null
                ? customDurationMinutes
                : defaultDuration;
    }
}
