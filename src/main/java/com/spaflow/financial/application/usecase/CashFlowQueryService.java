package com.spaflow.financial.application.usecase;

import com.spaflow.financial.application.port.in.CashFlowQueryUseCase;
import com.spaflow.financial.application.port.out.CashFlowReadPort;
import com.spaflow.financial.domain.exception.FinancialDomainException;
import com.spaflow.financial.domain.model.CashFlowSummary;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@Service
@Transactional(
        readOnly = true,
        isolation = Isolation.REPEATABLE_READ
)
public class CashFlowQueryService
        implements CashFlowQueryUseCase {

    private static final Duration MAX_PERIOD =
            Duration.ofDays(366);

    private final CashFlowReadPort cashFlow;

    public CashFlowQueryService(
            CashFlowReadPort cashFlow
    ) {
        this.cashFlow = cashFlow;
    }

    @Override
    public CashFlowSummary summarize(
            UUID tenantId,
            Instant fromInclusive,
            Instant toExclusive
    ) {

        if (tenantId == null) {
            throw new FinancialDomainException(
                    "Tenant is required"
            );
        }

        if (fromInclusive == null
                || toExclusive == null) {

            throw new FinancialDomainException(
                    "Cash flow period is required"
            );
        }

        if (!fromInclusive.isBefore(toExclusive)) {

            throw new FinancialDomainException(
                    "Invalid cash flow period"
            );
        }

        if (Duration.between(
                fromInclusive,
                toExclusive
        ).compareTo(MAX_PERIOD) > 0) {

            throw new FinancialDomainException(
                    "Cash flow period cannot exceed 366 days"
            );
        }

        return cashFlow.summarize(
                tenantId,
                fromInclusive,
                toExclusive
        );
    }
}
