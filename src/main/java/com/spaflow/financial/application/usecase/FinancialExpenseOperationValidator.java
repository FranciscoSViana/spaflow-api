package com.spaflow.financial.application.usecase;

import com.spaflow.financial.domain.exception.FinancialDomainException;
import com.spaflow.financial.domain.model.Money;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

public final class FinancialExpenseOperationValidator {

    private FinancialExpenseOperationValidator() {
    }

    public static void requireTenant(UUID tenantId) {

        requireId(tenantId, "Tenant");
    }

    public static void requireActor(UUID actorId) {

        requireId(actorId, "Actor");
    }

    public static void requireId(
            UUID id,
            String field
    ) {

        if (id == null) {

            throw new FinancialDomainException(
                    field + " is required"
            );
        }
    }

    public static void requirePositiveAmount(
            Money amount
    ) {

        if (amount == null || !amount.isPositive()) {

            throw new FinancialDomainException(
                    "Amount must be positive"
            );
        }
    }

    public static void requireIdempotencyKey(
            String key
    ) {

        if (key == null
                || key.isBlank()
                || key.length() > 128
                || !key.equals(key.trim())) {

            throw new FinancialDomainException(
                    "Invalid idempotency key"
            );
        }
    }

    public static String requiredText(
            String value,
            String field,
            int maxLength
    ) {

        String normalized = optionalText(
                value,
                field,
                maxLength
        );

        if (normalized == null) {

            throw new FinancialDomainException(
                    field + " is required"
            );
        }

        return normalized;
    }

    public static String optionalText(
            String value,
            String field,
            int maxLength
    ) {

        if (value == null) {
            return null;
        }

        String normalized = value.trim();

        if (normalized.isEmpty()) {
            return null;
        }

        if (normalized.length() > maxLength) {

            throw new FinancialDomainException(
                    field + " exceeds maximum length"
            );
        }

        return normalized;
    }

    public static Instant normalizeInstant(
            Instant instant
    ) {

        return instant == null
                ? null
                : instant.truncatedTo(ChronoUnit.MICROS);
    }

    public static Instant resolveOccurredAt(
            Instant requested,
            Instant now
    ) {

        if (now == null) {

            throw new FinancialDomainException(
                    "Current time is required"
            );
        }

        Instant normalizedNow = normalizeInstant(now);

        Instant occurredAt = requested == null
                ? normalizedNow
                : normalizeInstant(requested);

        if (occurredAt.isAfter(normalizedNow)) {

            throw new FinancialDomainException(
                    "Operation date cannot be in the future"
            );
        }

        return occurredAt;
    }

    public static void validateReversalDate(
            Instant paidAt,
            Instant reversedAt
    ) {

        if (paidAt == null || reversedAt == null) {

            throw new FinancialDomainException(
                    "Payment and reversal dates are required"
            );
        }

        Instant normalizedPaidAt =
                normalizeInstant(paidAt);

        Instant normalizedReversedAt =
                normalizeInstant(reversedAt);

        if (normalizedReversedAt.isBefore(
                normalizedPaidAt
        )) {

            throw new FinancialDomainException(
                    "Reversal cannot precede payment"
            );
        }
    }
}
