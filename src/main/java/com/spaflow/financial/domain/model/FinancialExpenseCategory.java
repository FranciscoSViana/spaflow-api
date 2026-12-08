package com.spaflow.financial.domain.model;

import java.time.Instant;
import java.util.UUID;

import static com.spaflow.financial.domain.policy.ExpenseOperationPolicy.*;

public record FinancialExpenseCategory(

        UUID id,
        UUID tenantId,
        String name,
        String description,
        boolean active,
        Instant createdAt,
        Instant updatedAt

) {

    public FinancialExpenseCategory {

        validateIdentity(id, tenantId);

        name = requiredText(
                name,
                120,
                "Nome da categoria"
        );

        description = optionalText(
                description,
                500,
                "Descrição da categoria"
        );

        validateDates(createdAt, updatedAt);
    }

    public static FinancialExpenseCategory create(
            UUID tenantId,
            String name,
            String description,
            Instant now
    ) {

        return new FinancialExpenseCategory(
                UUID.randomUUID(),
                tenantId,
                name,
                description,
                true,
                now,
                now
        );
    }

    public FinancialExpenseCategory update(
            String name,
            String description,
            Instant now
    ) {

        validateDates(updatedAt, now);

        return new FinancialExpenseCategory(
                id,
                tenantId,
                name,
                description,
                active,
                createdAt,
                now
        );
    }

    public FinancialExpenseCategory activate(
            Instant now
    ) {

        return changeActive(true, now);
    }

    public FinancialExpenseCategory deactivate(
            Instant now
    ) {

        return changeActive(false, now);
    }

    private FinancialExpenseCategory changeActive(
            boolean active,
            Instant now
    ) {

        validateDates(updatedAt, now);

        return new FinancialExpenseCategory(
                id,
                tenantId,
                name,
                description,
                active,
                createdAt,
                now
        );
    }
}
