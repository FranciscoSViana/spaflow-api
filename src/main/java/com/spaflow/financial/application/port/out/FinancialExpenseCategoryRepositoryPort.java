package com.spaflow.financial.application.port.out;

import com.spaflow.financial.domain.model.FinancialExpenseCategory;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FinancialExpenseCategoryRepositoryPort {

    void insert(FinancialExpenseCategory category);

    Optional<FinancialExpenseCategory> findById(
            UUID tenantId,
            UUID categoryId
    );

    Optional<FinancialExpenseCategory> findByIdForUpdate(
            UUID tenantId,
            UUID categoryId
    );

    Optional<FinancialExpenseCategory> findByName(
            UUID tenantId,
            String name
    );

    List<FinancialExpenseCategory> findAll(
            UUID tenantId,
            Boolean active,
            int limit,
            long offset
    );

    boolean update(FinancialExpenseCategory category);
}
