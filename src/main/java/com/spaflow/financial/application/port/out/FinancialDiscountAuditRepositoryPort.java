package com.spaflow.financial.application.port.out;

import com.spaflow.financial.domain.model.FinancialDiscountAudit;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FinancialDiscountAuditRepositoryPort {

    void insert(FinancialDiscountAudit audit);

    Optional<FinancialDiscountAudit> findByIdempotencyKey(
            UUID tenantId,
            String idempotencyKey
    );

    List<FinancialDiscountAudit> findByReceivableId(
            UUID tenantId,
            UUID receivableId
    );
}
