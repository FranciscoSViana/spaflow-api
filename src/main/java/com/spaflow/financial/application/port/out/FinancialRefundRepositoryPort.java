package com.spaflow.financial.application.port.out;

import com.spaflow.financial.domain.model.FinancialRefund;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FinancialRefundRepositoryPort {

    void insert(FinancialRefund refund);

    Optional<FinancialRefund> findById(
            UUID tenantId,
            UUID refundId
    );

    Optional<FinancialRefund> findByIdempotencyKey(
            UUID tenantId,
            String idempotencyKey
    );

    List<FinancialRefund> findByPaymentId(
            UUID tenantId,
            UUID paymentId
    );

    BigDecimal sumByPaymentId(
            UUID tenantId,
            UUID paymentId
    );

    BigDecimal sumByReceivableId(
            UUID tenantId,
            UUID receivableId
    );
}
