package com.spaflow.financial.adapter.in.web.dto;

import com.spaflow.financial.domain.model.CashFlowMovement;
import com.spaflow.financial.domain.model.CashFlowMovementType;
import com.spaflow.financial.domain.model.CashFlowSummary;
import com.spaflow.financial.domain.model.Money;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public final class CashFlowResponses {

    private CashFlowResponses() {
    }

    public record SummaryResponse(
            Instant fromInclusive,
            Instant toExclusive,
            String currency,
            BigDecimal customerPayments,
            BigDecimal customerRefunds,
            BigDecimal expensePayments,
            BigDecimal expenseReversals,
            BigDecimal totalInflows,
            BigDecimal totalOutflows,
            BigDecimal netCashFlow
    ) {

        public static SummaryResponse from(
                CashFlowSummary summary
        ) {

            return new SummaryResponse(
                    summary.fromInclusive(),
                    summary.toExclusive(),
                    summary.currency(),
                    summary.customerPayments().amount(),
                    summary.customerRefunds().amount(),
                    summary.expensePayments().amount(),
                    summary.expenseReversals().amount(),
                    summary.totalInflows(),
                    summary.totalOutflows(),
                    summary.netCashFlow()
            );
        }
    }

    public record MovementResponse(
            UUID id,
            CashFlowMovementType type,
            UUID referenceId,
            BigDecimal amount,
            BigDecimal signedAmount,
            boolean inflow,
            String currency,
            Instant occurredAt,
            String recordNumber,
            String referenceRecordNumber
    ) {

        public static MovementResponse from(
                CashFlowMovement movement,
                String recordNumber,
                String referenceRecordNumber
        ) {

            return new MovementResponse(
                    movement.id(),
                    movement.type(),
                    movement.referenceId(),
                    movement.amount().amount(),
                    movement.signedAmount(),
                    movement.isInflow(),
                    Money.CURRENCY,
                    movement.occurredAt(),
                    recordNumber,
                    referenceRecordNumber
            );
        }
    }
}
