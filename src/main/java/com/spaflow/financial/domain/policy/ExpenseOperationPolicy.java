package com.spaflow.financial.domain.policy;

import com.spaflow.financial.domain.exception.FinancialDomainException;
import com.spaflow.financial.domain.model.Money;
import com.spaflow.financial.domain.model.PaymentSource;

import java.time.Instant;
import java.util.UUID;

public final class ExpenseOperationPolicy {

    private ExpenseOperationPolicy() {
    }

    public static void require(
            boolean condition,
            String message
    ) {
        if (!condition) {
            throw new FinancialDomainException(message);
        }
    }

    public static String requiredText(
            String value,
            int maxLength,
            String field
    ) {

        require(value != null, field + " obrigatório.");

        String normalized = value.strip();

        require(
                !normalized.isBlank()
                        && normalized.length() <= maxLength,
                field + " inválido."
        );

        return normalized;
    }

    public static String optionalText(
            String value,
            int maxLength,
            String field
    ) {

        if (value == null || value.isBlank()) {
            return null;
        }

        return requiredText(value, maxLength, field);
    }

    public static void validateIdentity(
            UUID id,
            UUID tenantId
    ) {

        require(id != null, "Identificador obrigatório.");
        require(tenantId != null, "Tenant obrigatório.");
    }

    public static void validateIdempotency(
            String key,
            String fingerprint
    ) {

        require(
                key != null
                        && !key.isBlank()
                        && key.length() <= 128
                        && key.equals(key.strip()),
                "Chave de idempotência inválida."
        );

        require(
                fingerprint != null
                        && fingerprint.matches("^[0-9a-f]{64}$"),
                "Fingerprint inválido."
        );
    }

    public static void validateDates(
            Instant createdAt,
            Instant updatedAt
    ) {

        require(
                createdAt != null
                        && updatedAt != null
                        && !updatedAt.isBefore(createdAt),
                "Datas da operação inválidas."
        );
    }

    public static void validateMovement(
            Money amount,
            String key,
            String fingerprint,
            UUID actorId,
            Instant occurredAt,
            Instant createdAt
    ) {

        validateIdempotency(key, fingerprint);

        FinancialOperationPolicy.validate(
                amount,
                PaymentSource.MANUAL,
                key,
                fingerprint,
                null,
                null,
                actorId,
                occurredAt,
                createdAt
        );
    }
}
