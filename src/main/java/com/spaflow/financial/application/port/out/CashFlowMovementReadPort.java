package com.spaflow.financial.application.port.out;

import com.spaflow.financial.domain.model.CashFlowMovement;
import com.spaflow.financial.domain.model.CashFlowMovementType;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface CashFlowMovementReadPort {

    List<CashFlowMovement> findMovements(
            UUID tenantId,
            Instant fromInclusive,
            Instant toExclusive,
            CashFlowMovementType type,
            int limit,
            long offset
    );
}
