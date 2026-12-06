package com.spaflow.financial.application.port.out;

import com.spaflow.financial.domain.model.FinancialPayment;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FinancialPaymentRepositoryPort {

    void insert(FinancialPayment payment);

    Optional<FinancialPayment> findById(
            UUID tenantId,
            UUID paymentId
    );

    Optional<FinancialPayment> findByIdempotencyKey(
            UUID tenantId,
            String idempotencyKey
    );

    List<FinancialPayment> findByReceivableId(
            UUID tenantId,
            UUID receivableId
    );

    BigDecimal sumByReceivableId(
            UUID tenantId,
            UUID receivableId
    );
}
