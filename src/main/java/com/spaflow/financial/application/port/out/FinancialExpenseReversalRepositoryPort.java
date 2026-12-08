package com.spaflow.financial.application.port.out;

import com.spaflow.financial.domain.model.FinancialExpenseReversal;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FinancialExpenseReversalRepositoryPort {

    void insert(FinancialExpenseReversal reversal);

    Optional<FinancialExpenseReversal> findById(
            UUID tenantId,
            UUID reversalId
    );

    Optional<FinancialExpenseReversal> findByIdempotencyKey(
            UUID tenantId,
            String idempotencyKey
    );

    List<FinancialExpenseReversal> findByPaymentId(
            UUID tenantId,
            UUID paymentId,
            int limit,
            long offset
    );

    BigDecimal sumByPaymentId(
            UUID tenantId,
            UUID paymentId
    );

    BigDecimal sumByExpenseId(
            UUID tenantId,
            UUID expenseId
    );
}
