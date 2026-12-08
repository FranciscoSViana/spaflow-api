package com.spaflow.financial.application.port.out;

import com.spaflow.financial.domain.model.CashFlowSummary;

import java.time.Instant;
import java.util.UUID;

public interface CashFlowReadPort {

    CashFlowSummary summarize(
            UUID tenantId,
            Instant fromInclusive,
            Instant toExclusive
    );
}
