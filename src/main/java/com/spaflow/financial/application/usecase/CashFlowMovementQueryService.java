package com.spaflow.financial.application.usecase;

import com.spaflow.financial.application.exception.FinancialApplicationException;
import com.spaflow.financial.application.exception.FinancialApplicationException.Code;
import com.spaflow.financial.application.model.FinancialPage;
import com.spaflow.financial.application.port.in.CashFlowMovementQueryUseCase;
import com.spaflow.financial.application.port.out.CashFlowMovementReadPort;
import com.spaflow.financial.domain.model.CashFlowMovement;
import com.spaflow.financial.domain.model.CashFlowMovementType;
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
public class CashFlowMovementQueryService
        implements CashFlowMovementQueryUseCase {

    private static final Duration MAX_PERIOD =
            Duration.ofDays(366);

    private static final int MAX_PAGE_SIZE = 100;

    private static final long MAX_OFFSET = 100_000L;

    private final CashFlowMovementReadPort movements;

    public CashFlowMovementQueryService(
            CashFlowMovementReadPort movements
    ) {

        this.movements = movements;
    }

    @Override
    public FinancialPage<CashFlowMovement> findMovements(
            UUID tenantId,
            Instant fromInclusive,
            Instant toExclusive,
            CashFlowMovementType type,
            int page,
            int size
    ) {

        if (tenantId == null) {

            throw invalid(
                    "Tenant is required"
            );
        }

        validatePeriod(
                fromInclusive,
                toExclusive
        );

        long offset = validatePagination(
                page,
                size
        );

        return FinancialPage.from(
                movements.findMovements(
                        tenantId,
                        fromInclusive,
                        toExclusive,
                        type,
                        size + 1,
                        offset
                ),
                page,
                size
        );
    }

    private static void validatePeriod(
            Instant fromInclusive,
            Instant toExclusive
    ) {

        if (fromInclusive == null
                || toExclusive == null) {

            throw invalid(
                    "Cash flow period is required"
            );
        }

        if (!fromInclusive.isBefore(toExclusive)) {

            throw invalid(
                    "Invalid cash flow period"
            );
        }

        if (Duration.between(
                fromInclusive,
                toExclusive
        ).compareTo(MAX_PERIOD) > 0) {

            throw invalid(
                    "Cash flow period cannot exceed 366 days"
            );
        }
    }

    private static long validatePagination(
            int page,
            int size
    ) {

        if (page < 0) {

            throw invalid(
                    "Page cannot be negative"
            );
        }

        if (size < 1 || size > MAX_PAGE_SIZE) {

            throw invalid(
                    "Page size must be between 1 and 100"
            );
        }

        long offset = (long) page * size;

        if (offset > MAX_OFFSET) {

            throw invalid(
                    "Pagination offset exceeds allowed limit"
            );
        }

        return offset;
    }

    private static FinancialApplicationException invalid(
            String message
    ) {

        return new FinancialApplicationException(
                Code.INVALID_OPERATION,
                message
        );
    }
}
