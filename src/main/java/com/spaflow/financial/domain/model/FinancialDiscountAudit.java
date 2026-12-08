package com.spaflow.financial.domain.model;

import com.spaflow.financial.domain.exception.FinancialDomainException;

import java.time.Instant;
import java.util.UUID;

public record FinancialDiscountAudit(
        UUID id,
        UUID tenantId,
        UUID receivableId,
        Money previousDiscount,
        Money newDiscount,
        String reason,
        String idempotencyKey,
        String requestFingerprint,
        UUID createdBy,
        Instant createdAt
) {

    public FinancialDiscountAudit {

        if (id == null
                || tenantId == null
                || receivableId == null
                || previousDiscount == null
                || newDiscount == null
                || createdBy == null
                || createdAt == null) {

            throw new FinancialDomainException(
                    "Dados da auditoria financeira obrigatórios."
            );
        }

        if (reason == null
                || reason.isBlank()
                || reason.trim().length() > 500) {

            throw new FinancialDomainException(
                    "Justificativa do desconto inválida."
            );
        }

        reason = reason.trim();

        if (idempotencyKey == null
                || idempotencyKey.isBlank()
                || idempotencyKey.length() > 128) {

            throw new FinancialDomainException(
                    "Chave de idempotência inválida."
            );
        }

        if (requestFingerprint == null
                || !requestFingerprint.matches("[0-9a-f]{64}")) {

            throw new FinancialDomainException(
                    "Fingerprint financeiro inválido."
            );
        }
    }

    public static FinancialDiscountAudit create(
            FinancialReceivable previous,
            FinancialReceivable updated,
            String reason,
            String idempotencyKey,
            String fingerprint,
            UUID actorId,
            Instant now
    ) {

        if (!previous.id().equals(updated.id())
                || !previous.tenantId().equals(updated.tenantId())) {

            throw new FinancialDomainException(
                    "Recebíveis incompatíveis para auditoria."
            );
        }

        return new FinancialDiscountAudit(
                UUID.randomUUID(),
                previous.tenantId(),
                previous.id(),
                previous.discountAmount(),
                updated.discountAmount(),
                reason,
                idempotencyKey,
                fingerprint,
                actorId,
                now
        );
    }
}
