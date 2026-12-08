package com.spaflow.financial.application.port.out;

import com.spaflow.financial.domain.model.FinancialExpensePayment;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FinancialExpensePaymentRepositoryPort {

    void insert(FinancialExpensePayment payment);

    Optional<FinancialExpensePayment> findById(
            UUID tenantId,
            UUID paymentId
    );

    Optional<FinancialExpensePayment> findByIdempotencyKey(
            UUID tenantId,
            String idempotencyKey
    );

    List<FinancialExpensePayment> findByExpenseId(
            UUID tenantId,
            UUID expenseId,
            int limit,
            long offset
    );

    BigDecimal sumByExpenseId(
            UUID tenantId,
            UUID expenseId
    );
}
