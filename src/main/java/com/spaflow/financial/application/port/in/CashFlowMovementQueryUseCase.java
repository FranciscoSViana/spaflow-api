package com.spaflow.financial.application.port.in;

import com.spaflow.financial.application.model.FinancialPage;
import com.spaflow.financial.domain.model.CashFlowMovement;
import com.spaflow.financial.domain.model.CashFlowMovementType;

import java.time.Instant;
import java.util.UUID;

public interface CashFlowMovementQueryUseCase {

    FinancialPage<CashFlowMovement> findMovements(
            UUID tenantId,
            Instant fromInclusive,
            Instant toExclusive,
            CashFlowMovementType type,
            int page,
            int size
    );
}
