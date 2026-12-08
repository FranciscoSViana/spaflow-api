package com.spaflow.financial.application.port.in;

import com.spaflow.financial.domain.model.*;

import java.time.Instant;
import java.util.UUID;

public interface FinancialUseCase {

    OperationResult<FinancialReceivable> createReceivable(
            UUID tenantId,
            UUID appointmentId
    );

    ReceivableDetails getReceivable(
            UUID tenantId,
            UUID receivableId
    );

    OperationResult<FinancialDiscountAudit> applyDiscount(
            DiscountCommand command
    );

    OperationResult<FinancialPayment> registerPayment(
            PaymentCommand command
    );

    OperationResult<FinancialRefund> registerRefund(
            RefundCommand command
    );

    record OperationResult<T>(
            T value,
            boolean replayed
    ) {
    }

    record ReceivableDetails(
            FinancialReceivable receivable,
            ReceivableBalance balance
    ) {
    }

    record DiscountCommand(
            UUID tenantId,
            UUID receivableId,
            UUID actorId,
            Money discount,
            String reason,
            String idempotencyKey
    ) {
    }

    record PaymentCommand(
            UUID tenantId,
            UUID receivableId,
            UUID actorId,
            Money amount,
            PaymentMethod method,
            String notes,
            Instant receivedAt,
            String idempotencyKey
    ) {
    }

    record RefundCommand(
            UUID tenantId,
            UUID paymentId,
            UUID actorId,
            Money amount,
            String reason,
            Instant refundedAt,
            String idempotencyKey
    ) {
    }
}
