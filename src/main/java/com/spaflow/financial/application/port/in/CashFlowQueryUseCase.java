package com.spaflow.financial.application.port.in;

import com.spaflow.financial.domain.model.CashFlowSummary;

import java.time.Instant;
import java.util.UUID;

public interface CashFlowQueryUseCase {

    CashFlowSummary summarize(
            UUID tenantId,
            Instant fromInclusive,
            Instant toExclusive
    );
}
