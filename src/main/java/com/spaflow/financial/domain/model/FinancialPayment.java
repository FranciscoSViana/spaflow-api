package com.spaflow.financial.domain.model;

import com.spaflow.financial.domain.exception.FinancialDomainException;
import com.spaflow.financial.domain.policy.FinancialOperationPolicy;

import java.time.Instant;
import java.util.UUID;

public record FinancialPayment(

        UUID id,

        UUID tenantId,

        UUID receivableId,

        Money amount,

        PaymentMethod method,

        PaymentSource source,

        String idempotencyKey,

        String requestFingerprint,

        String externalReference,

        String provider,

        String notes,

        Instant receivedAt,

        UUID createdBy,

        Instant createdAt

) {

    public FinancialPayment {

        if (id == null
                || tenantId == null
                || receivableId == null
                || method == null) {

            throw new FinancialDomainException(
                    "Dados obrigatórios do pagamento inválidos."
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
                receivedAt,
                createdAt
        );

        if (notes != null) {

            notes = notes.trim();

            if (notes.length() > 1000) {

                throw new FinancialDomainException(
                        "Observação do pagamento muito longa."
                );
            }

            if (notes.isBlank()) {
                notes = null;
            }
        }
    }

    public static FinancialPayment createManual(

            UUID tenantId,

            UUID receivableId,

            Money amount,

            PaymentMethod method,

            String idempotencyKey,

            String requestFingerprint,

            String notes,

            Instant receivedAt,

            UUID actorId,

            Instant now

    ) {

        return new FinancialPayment(
                UUID.randomUUID(),
                tenantId,
                receivableId,
                amount,
                method,
                PaymentSource.MANUAL,
                idempotencyKey,
                requestFingerprint,
                null,
                null,
                notes,
                receivedAt,
                actorId,
                now
        );
    }

    public Money refundableAmount(Money totalRefunded) {

        if (totalRefunded == null) {

            throw new FinancialDomainException(
                    "Total estornado obrigatório."
            );
        }

        return amount.subtract(totalRefunded);
    }

    public void validateRefund(

            Money refundAmount,

            Money totalRefunded

    ) {

        if (refundAmount == null
                || !refundAmount.isPositive()) {

            throw new FinancialDomainException(
                    "Valor do estorno deve ser positivo."
            );
        }

        Money available =
                refundableAmount(totalRefunded);

        if (refundAmount.isGreaterThan(available)) {

            throw new FinancialDomainException(
                    "Estorno superior ao valor disponível."
            );
        }
    }
}
