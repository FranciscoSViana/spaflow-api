package com.spaflow.financial.domain.model;

import com.spaflow.financial.domain.exception.FinancialDomainException;
import com.spaflow.financial.domain.policy.FinancialOperationPolicy;

import java.time.Instant;
import java.util.UUID;

public record FinancialRefund(

        UUID id,

        UUID tenantId,

        UUID paymentId,

        Money amount,

        String reason,

        PaymentSource source,

        String idempotencyKey,

        String requestFingerprint,

        String provider,

        String externalReference,

        Instant refundedAt,

        UUID createdBy,

        Instant createdAt

) {

    public FinancialRefund {

        if (id == null
                || tenantId == null
                || paymentId == null) {

            throw new FinancialDomainException(
                    "Dados obrigatórios do estorno inválidos."
            );
        }

        if (reason == null || reason.isBlank()) {

            throw new FinancialDomainException(
                    "Motivo do estorno obrigatório."
            );
        }

        reason = reason.trim();

        if (reason.length() > 500) {

            throw new FinancialDomainException(
                    "Motivo do estorno muito longo."
            );
        }

        FinancialOperationPolicy.validate(
                amount,
                source,
                idempotencyKey,
                requestFingerprint,
                provider,
                externalReference,
                createdBy,
                refundedAt,
                createdAt
        );
    }

    public static FinancialRefund createManual(

            UUID tenantId,

            UUID paymentId,

            Money amount,

            String reason,

            String idempotencyKey,

            String requestFingerprint,

            Instant refundedAt,

            UUID actorId,

            Instant now

    ) {

        return new FinancialRefund(
                UUID.randomUUID(),
                tenantId,
                paymentId,
                amount,
                reason,
                PaymentSource.MANUAL,
                idempotencyKey,
                requestFingerprint,
                null,
                null,
                refundedAt,
                actorId,
                now
        );
    }
}
